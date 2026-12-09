package com.kordi_api.admin;

import com.kordi_api.global.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/auth")
@RequiredArgsConstructor
public class AdminAuthController {
  private final AdminSessions sessions;

  @PostMapping("/login")
  public ApiResponse<AdminSessions.SessionToken> login(@RequestBody Credentials body) {
    return ApiResponse.success(sessions.login(body.email(), body.password()));
  }

  @PostMapping("/logout")
  public ApiResponse<Void> logout(@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
    sessions.revoke(authorization.substring("Bearer ".length()));
    return ApiResponse.success();
  }

  public record Credentials(String email, String password) {
    @Override
    public String toString() {
      return "AdminCredentials[redacted]";
    }
  }
}
