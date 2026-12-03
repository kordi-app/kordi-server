package com.kordi_api.accompaniment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record AccompanimentProgressRequest(
    @NotNull @Pattern(regexp = "pop|jazz|rnb") String lesson,
    @NotNull @Pattern(regexp = "guided|play") String mode,
    @NotNull @Size(min = 3, max = 4) List<@NotNull BarResult> results) {

  public enum BarResult {
    ON_TIME,
    LATE,
    MISSED
  }
}
