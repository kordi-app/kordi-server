package com.kordi_api.character.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kordi_api.character.dto.AppearanceDto;
import com.kordi_api.global.exception.CoreException;
import java.util.List;
import org.junit.jupiter.api.Test;

class CharacterServiceTest {

  @Test
  void musicBoxBroochMustBeUnlockedBeforeItCanBeWorn() {
    var brooch = new AppearanceDto("cream", null, "default", "musicbox-brooch", null);
    assertThatThrownBy(() -> CharacterService.validate(brooch, List.of()))
        .isInstanceOf(CoreException.class);
    assertThatCode(() -> CharacterService.validate(brooch, List.of("musicbox-brooch")))
        .doesNotThrowAnyException();
  }

  @Test
  void 목록에_있는_아이템이면_통과한다() {
    assertThatCode(
            () ->
                CharacterService.validate(
                    new AppearanceDto("mint", "beret", "smile", "scarf", null), List.of()))
        .doesNotThrowAnyException();
    assertThatCode(
            () ->
                CharacterService.validate(
                    new AppearanceDto("cream", null, "default", null, null), List.of()))
        .doesNotThrowAnyException();
  }

  @Test
  void 목록에_없는_값은_거절한다() {
    assertThatThrownBy(
            () ->
                CharacterService.validate(
                    new AppearanceDto("gold", null, "default", null, null), List.of()))
        .isInstanceOf(CoreException.class);
    assertThatThrownBy(
            () ->
                CharacterService.validate(
                    new AppearanceDto("cream", "tophat", "default", null, null), List.of()))
        .isInstanceOf(CoreException.class);
  }

  @Test
  void 얻지_못한_보상_모자는_쓸_수_없다() {
    assertThatThrownBy(
            () ->
                CharacterService.validate(
                    new AppearanceDto("cream", "star-crown", "default", null, null),
                    List.of("crown")))
        .isInstanceOf(CoreException.class);
    assertThatCode(
            () ->
                CharacterService.validate(
                    new AppearanceDto("cream", "crown", "default", null, null), List.of("crown")))
        .doesNotThrowAnyException();
  }

  @Test
  void 펫은_얻은_뒤에만_데리고_다닐_수_있다() {
    assertThatThrownBy(
            () ->
                CharacterService.validate(
                    new AppearanceDto("cream", null, "default", null, "moon-whale"), List.of()))
        .isInstanceOf(CoreException.class);
    assertThatThrownBy(
            () ->
                CharacterService.validate(
                    new AppearanceDto("cream", null, "default", null, "dragon"), List.of("dragon")))
        .isInstanceOf(CoreException.class);
    assertThatCode(
            () ->
                CharacterService.validate(
                    new AppearanceDto("cream", null, "default", null, "moon-whale"),
                    List.of("moon-whale")))
        .doesNotThrowAnyException();
  }

  @Test
  void 황금_목걸이는_동굴에서_찾은_뒤에만_걸_수_있다() {
    var necklace = new AppearanceDto("cream", null, "default", "gold-necklace", null);
    assertThatThrownBy(() -> CharacterService.validate(necklace, List.of()))
        .isInstanceOf(CoreException.class);
    assertThatCode(() -> CharacterService.validate(necklace, List.of("gold-necklace")))
        .doesNotThrowAnyException();
    // 보통 액세서리는 그대로 자유롭게
    assertThatCode(
            () ->
                CharacterService.validate(
                    new AppearanceDto("cream", null, "default", "scarf", null), List.of()))
        .doesNotThrowAnyException();
  }
}
