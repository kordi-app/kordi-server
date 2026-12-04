package com.kordi_api.harbor;

import com.kordi_api.user.entity.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "harbor_ledgers")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class HarborAccount {
  @Id
  @Column(name = "user_id")
  private Long userId;

  @OneToOne(fetch = FetchType.LAZY, optional = false)
  @MapsId
  @JoinColumn(name = "user_id", foreignKey = @ForeignKey(name = "fk_harbor_ledger_user"))
  @OnDelete(action = OnDeleteAction.CASCADE)
  private User user;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, columnDefinition = "json")
  @Setter
  private String ledger;
}
