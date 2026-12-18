"""Rehearse the Flyway migration on a disposable MySQL 8.4 container, never on a configured DB."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import re
import subprocess
import time

HERE = Path(__file__).resolve().parent
MIGRATIONS = HERE.parents[1] / "src/main/resources/db/migration"


def docker(*args, **kwargs):
    return subprocess.run(["docker", *args], text=True, capture_output=True, **kwargs)


def check(container):
    def sql(query, *, fails=None):
        p = docker("exec", "-i", container, "mysql", "-uroot", "--batch",
                   "--skip-column-names", "--default-character-set=utf8mb4", "rehearsal", input=query)
        if fails is not None:
            if not p.returncode or not re.search(fails, p.stderr):
                raise AssertionError(f"Expected {fails}, got {p.stderr} in {query[:160]}")
        elif p.returncode:
            raise AssertionError(p.stderr)
        return p.stdout.strip()

    def expect(query, expected):
        result = sql(query)
        if result != str(expected):
            raise AssertionError(f"{query[:150]}: expected {expected}, got {result}")

    versions = [str(n) for n in range(1, 16)] + ["15_1", "15_2", "15_3"]
    for version in versions:
        if version == "15_1":
            sql("""
                INSERT INTO users(id,email,nickname,oauth_id,oauth_provider,role) VALUES
                (1,'one@qa.invalid','one','one','GOOGLE','USER'),
                (2,'two@qa.invalid','two','two','GOOGLE','USER');
                INSERT INTO character_unlocks(user_id,item) VALUES (1,'moon-whale');
                INSERT INTO character_appearances(user_id,body,face,pet) VALUES (1,'cream','default','moon-whale');
                INSERT INTO harbor_ledgers(user_id,ledger) VALUES
                  (1,'{"coins":41,"potions":{"health":2,"revival":1,"version":3},"wardrobe":{"owned":["buoy-cap"],"look":{"headwear":"buoy-cap"}}}'),
                  (2,'{"coins":5}');
            """)
        path, = MIGRATIONS.glob(f"V{version}__*.sql")
        sql(path.read_text())
    baseline_query = """
        SELECT b.id,b.user_id,b.item_code,b.quantity,IFNULL(e.slot,'-')
        FROM user_items b LEFT JOIN user_equipment e ON e.user_item_id=b.id ORDER BY b.id;
        SELECT user_id,ledger FROM harbor_ledgers ORDER BY user_id;
        SELECT user_id,item_code,event_key,reason,quantity_delta,created_at FROM item_history ORDER BY id;
    """
    baseline = sql(baseline_query)
    sql((MIGRATIONS / "V15_4__inventory_instances.sql").read_text())
    expect(baseline_query, baseline)
    print("PASS  V1 to V15.3 to V15.4, existing IDs, equipment, receipts and ledgers preserved")
    expect("""SELECT COUNT(*) FROM item_history h JOIN user_items b ON b.id=h.user_item_id
              WHERE h.event_key='starter:cadence' AND h.user_id=b.user_id""", 2)
    # A real Java service must throw on a failed compare-and-set. This test-only
    # procedure gives the disposable SQL session the same rollback behaviour.
    sql("""
        DELIMITER //
        CREATE PROCEDURE qa_require_one(IN affected INTEGER)
        BEGIN
          IF affected <> 1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='expected one affected row';
          END IF;
        END//
        DELIMITER ;
    """)
    duplicate = "ERROR 1062"
    check_failed = "ERROR 3819"
    bad_reference = "ERROR 1452"
    protected = "ERROR 1451"
    add = "INSERT INTO user_items(user_id,item_code,storage_kind,quantity,grant_key,acquired_at) VALUES "
    sql(add + "(1,'cadence','INSTANCE',1,'starter:cadence',NOW(6))", fails=duplicate)
    sql(add + "(1,'moon-whale','UNLOCK',1,NULL,NOW(6))", fails=duplicate)
    sql(add + "(1,'health-potion','STACK',4,NULL,NOW(6))", fails=duplicate)
    sql(add + "(1,'health-potion','INSTANCE',1,'wrong',NOW(6))", fails=bad_reference)
    sql(add + "(1,'cadence','INSTANCE',2,'wrong',NOW(6))", fails=check_failed)
    sql("""INSERT INTO user_items(user_id,item_code,storage_kind,place,quantity,acquired_at)
           VALUES(1,'health-potion','STACK','VAULT',7,NOW(6))""")
    expect("SELECT quantity FROM user_items WHERE user_id=1 AND item_code='health-potion' AND place='BAG'", 2)
    sql("""INSERT INTO user_equipment(user_id,slot,user_item_id,item_code)
           SELECT user_id,'CONSUMABLE',id,item_code FROM user_items
           WHERE user_id=1 AND item_code='health-potion' AND place='BAG'""", fails=check_failed)
    print("PASS  starter retry, unique unlock, stack per location, storage type and quantity guards")

    # Test-only fixture values. No production prices, monsters or chance tables are installed.
    sql("""
        INSERT INTO items(code,kind,sellable,storage_kind) VALUES
            ('qa-sword','WEAPON',1,'INSTANCE'),('qa-metal','MATERIAL',0,'STACK');
        INSERT INTO weapon_definitions SELECT 'qa-sword',weapon_type,attack_speed,
            light_action,heavy_action,light_fp,heavy_fp FROM weapon_definitions WHERE item_code='cadence';
    """)
    kill = """
        START TRANSACTION;
        SELECT user_id FROM harbor_ledgers WHERE user_id=1 FOR UPDATE;
        INSERT INTO inventory_operations(user_id,event_key,reason,note_delta,created_at)
            VALUES(1,'kill:qa:1','KILL',4,NOW(6));
        UPDATE harbor_ledgers SET ledger=JSON_SET(ledger,'$.coins',
            JSON_VALUE(ledger,'$.coins' RETURNING SIGNED)+4) WHERE user_id=1;
        INSERT INTO hunt_kills(id,user_id,hunt_id,spawn_serial,region_code,monster_code,rules_version,event_key,killed_at)
            VALUES(10,1,UNHEX(REPEAT('01',16)),1,'qa-map','qa-boss','qa-v1','kill:qa:1',NOW(6));
        INSERT INTO field_drops(kill_id,drop_no,user_id,item_code,storage_kind,quantity,affixes,pos_x,pos_y,pos_z) VALUES
            (10,1,1,'qa-sword','INSTANCE',1,'[{"stat":"strength","value":2}]',1,0,1),
            (10,2,1,'qa-sword','INSTANCE',1,'[{"stat":"strength","value":5}]',2,0,1);
        COMMIT;
    """
    wallet = "SELECT JSON_VALUE(ledger,'$.coins' RETURNING SIGNED) FROM harbor_ledgers WHERE user_id=1"
    sql(kill)
    sql(kill, fails=duplicate)
    sql(kill.replace("kill:qa:1", "kill:qa:other").replace("VALUES(10,1,UNHEX", "VALUES(11,1,UNHEX"),
        fails="uk_hunt_spawn")
    expect(wallet, 45)
    expect("SELECT COUNT(*) FROM field_drops WHERE picked_at IS NULL", 2)
    expect("SELECT COUNT(*) FROM user_items WHERE item_code='qa-sword'", 0)
    sql("""INSERT INTO field_drops(kill_id,drop_no,user_id,item_code,storage_kind,quantity,pos_x,pos_y,pos_z)
           VALUES(10,3,2,'qa-sword','INSTANCE',1,1,0,1)""", fails=bad_reference)
    print("PASS  one wallet credit per spawn, duplicate rolls back, no gear until pickup")

    # Capacity rule for this fixture only. Count instance rows, allow one base slot
    # already occupied by Cadence. Field, range and pet eligibility are assumed.
    def pickup(number, actor):
        return sql(f"""
            START TRANSACTION;
            SELECT user_id FROM harbor_ledgers WHERE user_id=1 FOR UPDATE;
            SET @capacity=1+COALESCE((SELECT extra_bag_slots FROM inventory_expansions WHERE user_id=1),0);
            SET @used=(SELECT COUNT(*) FROM user_items
                       WHERE user_id=1 AND place='BAG' AND storage_kind='INSTANCE');
            SET @key='pickup:10:{number}' COLLATE utf8mb4_unicode_ci;
            INSERT INTO inventory_operations(user_id,event_key,reason,note_delta,created_at)
            SELECT user_id,@key,'PICKUP',0,NOW(6) FROM field_drops
            WHERE kill_id=10 AND drop_no={number} AND user_id=1 AND picked_at IS NULL
              AND (expires_at IS NULL OR expires_at>NOW(6)) AND @used<@capacity;
            SET @won=ROW_COUNT();
            UPDATE field_drops SET picked_at=NOW(6),picked_by='{actor}',pickup_key=@key
              WHERE kill_id=10 AND drop_no={number} AND picked_at IS NULL AND @won=1;
            INSERT INTO user_items(user_id,item_code,storage_kind,quantity,grant_key,affixes,acquired_at)
            SELECT user_id,item_code,storage_kind,quantity,@key,affixes,NOW(6)
              FROM field_drops WHERE kill_id=10 AND drop_no={number} AND @won=1;
            INSERT INTO item_history(user_id,item_code,user_item_id,event_key,reason,quantity_delta,to_place,created_at)
            SELECT user_id,item_code,id,@key,'PICKUP',1,'BAG',NOW(6)
              FROM user_items WHERE user_id=1 AND grant_key=@key AND @won=1;
            COMMIT;
            SELECT @won;
        """).splitlines()[-1]

    if pickup(1, "PLAYER") != "0":
        raise AssertionError("full bag consumed drop")
    expect("SELECT COUNT(*) FROM field_drops WHERE picked_at IS NULL", 2)
    sql("INSERT INTO inventory_expansions(user_id,extra_bag_slots) VALUES (1,1)")
    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(lambda actor: pickup(1, actor), ["PET", "PLAYER"]))
    if sorted(results) != ["0", "1"] or pickup(2, "PLAYER") != "0":
        raise AssertionError(results)
    sql("UPDATE inventory_expansions SET extra_bag_slots=2 WHERE user_id=1")
    if pickup(2, "PLAYER") != "1":
        raise AssertionError("pickup failed after expansion")
    expect(wallet, 45)
    expect("""SELECT GROUP_CONCAT(JSON_VALUE(affixes,'$[0].value') ORDER BY grant_key)
              FROM user_items WHERE item_code='qa-sword'""", "2,5")
    expect("SELECT COUNT(*) FROM item_history WHERE reason='PICKUP'", 2)
    print("PASS  full bag, expansion, concurrent pet/player pickup, two swords with different rolls")

    sword = int(sql("SELECT id FROM user_items WHERE user_id=1 AND grant_key='pickup:10:1'"))
    equip = f"""UPDATE user_equipment SET user_item_id={sword}, item_code='qa-sword'
                WHERE slot='WEAPON' AND user_id="""
    sql(equip + "2", fails=bad_reference)
    sql(equip.replace("slot='WEAPON'", "slot='PET'") + "1", fails=bad_reference)
    sql(equip + "1")
    sql(f"UPDATE user_items SET place='VAULT' WHERE id={sword}", fails=protected)
    sql(f"""
        START TRANSACTION;
        INSERT INTO inventory_operations(user_id,event_key,reason,note_delta,created_at)
            VALUES(1,'qa:upgrade','ENHANCE',0,NOW(6));
        UPDATE user_items SET enhancement=1, revision=revision+1 WHERE id={sword}
          AND user_id=1 AND revision=0 AND place='BAG';
        CALL qa_require_one(ROW_COUNT());
        INSERT INTO item_history(user_id,item_code,event_key,user_item_id,reason,quantity_delta,
                                 old_enhancement,new_enhancement,created_at)
            VALUES(1,'qa-sword','qa:upgrade',{sword},'ENHANCE',0,0,1,NOW(6));
        COMMIT;
    """)
    expect(f"""UPDATE user_items SET enhancement=2 WHERE id={sword} AND revision=0;
               SELECT ROW_COUNT()""", 0)
    expect("""SELECT GROUP_CONCAT(enhancement ORDER BY grant_key)
              FROM user_items WHERE item_code='qa-sword'""", "1,0")
    sql(f"""
        START TRANSACTION;
        UPDATE user_equipment SET user_item_id=(SELECT id FROM user_items WHERE
            user_id=1 AND grant_key='starter:cadence'),item_code='cadence'
            WHERE user_id=1 AND slot='WEAPON';
        UPDATE user_items SET place='VAULT',revision=revision+1 WHERE id={sword};
        COMMIT;
    """)
    sql(equip + "1", fails=bad_reference)
    sql(f"UPDATE user_items SET place='BAG',revision=revision+1 WHERE id={sword}")
    expect(f"""SELECT enhancement,JSON_VALUE(affixes,'$[0].value') FROM user_items
               WHERE id={sword} AND place='BAG'""", "1\t2")
    print("PASS  owner, slot, equipped storage guard, per-sword upgrade, stale revision and vault round trip")

    # The single event has an input and an output. Retiring the instance keeps the
    # original drop and enhancement history accessible after it leaves the bag.
    dismantle = f"""
        START TRANSACTION;
        INSERT INTO inventory_operations(user_id,event_key,reason,note_delta,created_at)
            VALUES(1,'qa:break','DISMANTLE',0,NOW(6));
        UPDATE user_items SET place='RETIRED',quantity=0,revision=revision+1
            WHERE user_id=1 AND id={sword} AND place='BAG' AND revision=3;
        CALL qa_require_one(ROW_COUNT());
        INSERT INTO user_items(user_id,item_code,storage_kind,quantity,acquired_at)
            VALUES(1,'qa-metal','STACK',3,NOW(6));
        INSERT INTO item_history(user_id,item_code,event_key,line_no,user_item_id,
                                 reason,quantity_delta,from_place,to_place,created_at) VALUES
            (1,'qa-sword','qa:break',1,{sword},'DISMANTLE',-1,'BAG','RETIRED',NOW(6)),
            (1,'qa-metal','qa:break',2,NULL,'DISMANTLE',3,NULL,'BAG',NOW(6));
        COMMIT;
    """
    sql(dismantle.replace("3,NULL,'BAG'", "3,NULL,'INVALID'"), fails=check_failed)
    expect(f"SELECT place FROM user_items WHERE id={sword}", "BAG")
    expect("SELECT COUNT(*) FROM user_items WHERE item_code='qa-metal'", 0)
    sql(dismantle)
    sql(dismantle, fails=duplicate)
    expect(f"SELECT COUNT(*) FROM item_history WHERE user_item_id={sword}", 3)
    expect("SELECT COUNT(*) FROM item_history WHERE event_key='qa:break'", 2)
    expect(f"""UPDATE user_items SET quantity=0,place='RETIRED' WHERE id={sword}
               AND place='BAG' AND revision=3; SELECT ROW_COUNT()""", 0)
    sql(f"DELETE FROM user_items WHERE id={sword}", fails=protected)
    sql(equip + "1", fails=bad_reference)
    print("PASS  multi-line dismantling, rollback, sale after retirement rejected, history retained")

    sql("INSERT INTO learned_spells VALUES(1,'qa-magic',NOW(6))")
    sql("INSERT INTO spell_memory VALUES(2,1,'qa-magic')", fails=bad_reference)
    sql("INSERT INTO spell_memory VALUES(1,1,'qa-unknown')", fails=bad_reference)
    sql("INSERT INTO spell_memory VALUES(1,1,'qa-magic')")
    sql("INSERT INTO spell_memory VALUES(1,1,'qa-magic')", fails=duplicate)
    sql("DELETE FROM spell_memory WHERE user_id=1")
    expect("SELECT COUNT(*) FROM learned_spells WHERE user_id=1", 1)
    print("PASS  only learned magic can be slotted, removing it preserves knowledge")

    # A second material stack is not created by crafting. Reusing a craft ID must
    # not consume the ingredients a second time or produce another instance.
    craft = """
        START TRANSACTION;
        SELECT user_id FROM harbor_ledgers WHERE user_id=1 FOR UPDATE;
        INSERT INTO inventory_operations(user_id,event_key,reason,note_delta,created_at)
            VALUES(1,'qa:make','CRAFT',0,NOW(6));
        UPDATE user_items SET quantity=quantity-2,revision=revision+1
            WHERE user_id=1 AND item_code='qa-metal' AND place='BAG' AND quantity=3;
        CALL qa_require_one(ROW_COUNT());
        INSERT INTO user_items(user_id,item_code,storage_kind,quantity,grant_key,acquired_at)
            VALUES(1,'qa-sword','INSTANCE',1,'qa:make:1',NOW(6));
        SET @crafted=LAST_INSERT_ID();
        INSERT INTO item_history(user_id,item_code,event_key,line_no,user_item_id,
                                 reason,quantity_delta,created_at) VALUES
          (1,'qa-metal','qa:make',1,NULL,'CRAFT',-2,NOW(6)),
          (1,'qa-sword','qa:make',2,@crafted,'CRAFT',1,NOW(6));
        COMMIT;
    """
    sql(craft)
    sql(craft, fails=duplicate)
    sql(craft.replace("qa:make", "qa:make-again"), fails="expected one affected row")
    expect("SELECT quantity FROM user_items WHERE item_code='qa-metal'", 1)
    expect("SELECT COUNT(*) FROM user_items WHERE grant_key='qa:make:1'", 1)
    print("PASS  one craft consumes materials once and creates one new instance")

    sell = """
        START TRANSACTION;
        SELECT user_id FROM harbor_ledgers WHERE user_id=1 FOR UPDATE;
        INSERT INTO inventory_operations(user_id,event_key,reason,note_delta,created_at)
            VALUES(1,'qa:sell','NPC_SALE',3,NOW(6));
        SELECT b.id INTO @sold FROM user_items b JOIN items i ON i.code=b.item_code
            WHERE b.user_id=1 AND b.grant_key='qa:make:1' AND i.sellable=1
              AND b.place='BAG' AND b.revision=0 FOR UPDATE;
        UPDATE user_items SET place='RETIRED',quantity=0,revision=revision+1 WHERE id=@sold;
        CALL qa_require_one(ROW_COUNT());
        INSERT INTO item_history(user_id,item_code,user_item_id,event_key,reason,quantity_delta,created_at)
            VALUES(1,'qa-sword',@sold,'qa:sell','NPC_SALE',-1,NOW(6));
        UPDATE harbor_ledgers SET ledger=JSON_SET(ledger,'$.coins',
            JSON_VALUE(ledger,'$.coins' RETURNING SIGNED)+3) WHERE user_id=1;
        COMMIT;
    """
    sql(sell)
    sql(sell, fails=duplicate)
    sql(sell.replace("qa:sell", "qa:sell-again"), fails="expected one affected row")
    expect("SELECT COUNT(*) FROM inventory_operations WHERE event_key='qa:sell-again'", 0)
    expect(wallet, 48)
    expect("SELECT quantity FROM user_items WHERE grant_key='qa:make:1'", 0)
    print("PASS  a sale retires the chosen sword and the payout cannot be replayed")

    # Explicit erasure order for accounts with retained instance history.
    sql("""START TRANSACTION;
           DELETE FROM inventory_operations WHERE user_id=1;
           DELETE FROM character_unlocks WHERE user_id=1;
           DELETE FROM character_appearances WHERE user_id=1;
           DELETE FROM users WHERE id=1;
           COMMIT;""")
    expect("SELECT COUNT(*) FROM field_drops WHERE user_id=1", 0)
    expect("SELECT COUNT(*) FROM user_items WHERE user_id=2", 8)
    print("PASS  account erasure order and isolation of the other account")



def main():
    run = docker("run", "--rm", "-d", "--network=none", "--tmpfs", "/var/lib/mysql",
                 "-e", "MYSQL_ALLOW_EMPTY_PASSWORD=yes", "-e", "MYSQL_DATABASE=rehearsal",
                 "mysql:8.4", "--character-set-server=utf8mb4", "--collation-server=utf8mb4_unicode_ci")
    if run.returncode:
        raise RuntimeError(run.stderr)
    container = run.stdout.strip()
    try:
        for _ in range(90):
            if docker("exec", container, "mysql", "-h127.0.0.1", "-uroot", "rehearsal", "-e", "SELECT 1").returncode == 0:
                break
            time.sleep(1)
        else:
            raise RuntimeError("Temporary MySQL did not start")
        check(container)
    finally:
        docker("rm", "-f", container)


if __name__ == "__main__":
    main()
