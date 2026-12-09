package com.kordi_api.admin;

import com.kordi_api.auth.dto.LoginCodeExchangeRequest;
import com.kordi_api.global.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/auth")
@RequiredArgsConstructor
public class AdminAuthController {
  private final AdminSessions sessions;

  @PostMapping("/exchange")
  public ApiResponse<AdminSessions.SessionToken> exchange(
      @RequestBody LoginCodeExchangeRequest body) {
    return ApiResponse.success(sessions.exchange(body.code(), body.nonce()));
  }

  @PostMapping("/logout")
  public ApiResponse<Void> logout(@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
    sessions.revoke(authorization.substring("Bearer ".length()));
    return ApiResponse.success();
  }
}
