package com.learnrun.elevation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 요청 points와 같은 길이·순서의 고도(m). 데이터가 없는 점은 null이다. 응답 값도 로그에 남기지 않도록 toString에는 개수만 넣는다.
 *
 * @param dataset 사용한 DEM 식별자. 임시 기본값 {@code copernicus-glo30}.
 */
public record ElevationLookupResponse(String dataset, List<Double> elevationsMeters) {
  public ElevationLookupResponse {
    // null 원소를 허용해야 해서 List.copyOf를 쓰지 않는다.
    elevationsMeters = Collections.unmodifiableList(new ArrayList<>(elevationsMeters));
  }

  @Override
  public String toString() {
    return "ElevationLookupResponse[dataset="
        + dataset
        + ", points="
        + elevationsMeters.size()
        + "]";
  }
}
