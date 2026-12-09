package com.kordi_api.admin;

import com.kordi_api.global.common.ApiResponse;
import com.kordi_api.global.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminPlayerController {
  private final AdminPlayerService players;

  @GetMapping("/session")
  public ApiResponse<AdminPlayerService.Operator> session(@LoginUser Long actorId) {
    return ApiResponse.success(players.session(actorId));
  }

  @GetMapping("/dashboard")
  public ApiResponse<AdminPlayerService.Dashboard> dashboard(@LoginUser Long actorId) {
    return ApiResponse.success(players.dashboard(actorId));
  }

  @GetMapping("/players")
  public ApiResponse<AdminPlayerService.PlayerSearch> search(
      @LoginUser Long actorId,
      @RequestParam(required = false) String name,
      @RequestParam(required = false) Long cursor,
      @RequestParam(defaultValue = "RECENT") AdminPlayerService.PlayerOrder order) {
    return ApiResponse.success(players.browse(actorId, name, cursor, order));
  }

  @GetMapping("/players/{playerId}")
  public ApiResponse<AdminPlayerService.PlayerDetail> detail(
      @LoginUser Long actorId, @PathVariable Long playerId) {
    return ApiResponse.success(players.detail(actorId, playerId));
  }
}
