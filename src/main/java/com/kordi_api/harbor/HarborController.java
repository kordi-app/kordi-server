package com.kordi_api.harbor;

import com.kordi_api.global.common.ApiResponse;
import com.kordi_api.global.security.LoginUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/harbor/me")
@RequiredArgsConstructor
public class HarborController {
  private final HarborService harbor;

  @GetMapping
  public ApiResponse<HarborLedger.Change> get(@LoginUser Long userId) {
    return ApiResponse.success(harbor.get(userId));
  }

  @GetMapping("/defeat")
  public ApiResponse<HuntRecovery> recovery(@LoginUser Long userId) {
    return ApiResponse.success(harbor.recovery(userId));
  }

  @PostMapping("/defeat")
  public ApiResponse<HuntRecovery> report(
      @LoginUser Long userId, @RequestBody @Valid HuntRecovery.Report report) {
    return ApiResponse.success(harbor.report(userId, report));
  }

  @PostMapping
  public ApiResponse<HarborLedger.Change> change(
      @LoginUser Long userId, @RequestBody @Valid HarborLedger.Action action) {
    return ApiResponse.success(harbor.change(userId, action));
  }
}
