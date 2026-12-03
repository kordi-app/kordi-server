package com.kordi_api.accompaniment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record AccompanimentProgressRequest(
    @NotNull @Size(min = 1, max = 8) String lesson,
    @NotNull @Pattern(regexp = "guided|play") String mode,
    @NotNull @Size(min = 2, max = 8) List<@NotNull BarResult> results) {

  public enum BarResult {
    MATCHED,
    ON_TIME,
    LATE,
    MISSED
  }
}
