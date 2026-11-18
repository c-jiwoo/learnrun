package com.learnrun.elevation;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 009 DEM 고도 조회(specs/009-run-result-report/contracts/openapi.yaml {@code lookupElevation}). 종료
 * 처리에서 한 번 부른다. 인증은 SecurityConfig의 기본 규칙(로그인 필요)을 따른다.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ElevationController {
  private final ElevationService service;

  @PostMapping("/elevation:lookup")
  public ElevationLookupResponse lookup(@RequestBody ElevationLookupRequest request) {
    return service.lookup(request);
  }
}
