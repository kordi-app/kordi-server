package com.kordi_api.accompaniment;

import com.kordi_api.global.common.ApiResponse;
import com.kordi_api.global.security.LoginUser;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/accompaniment/progress")
@RequiredArgsConstructor
public class AccompanimentProgressController {

  private final AccompanimentProgressService progress;

  @GetMapping
  public ApiResponse<List<AccompanimentProgressResponse>> getAccompanimentProgress(
      @LoginUser Long userId) {
    return ApiResponse.success(progress.findAll(userId));
  }

  @PutMapping
  public ApiResponse<AccompanimentProgressResponse> saveAccompanimentProgress(
      @LoginUser Long userId, @Valid @RequestBody AccompanimentProgressRequest request) {
    return ApiResponse.success(progress.record(userId, request));
  }
}
