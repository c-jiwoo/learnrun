// 015 대시보드 지도(T050, web-protocol 5절).
// - 코스(회색), 실제 위치(초록), 오차를 더한 공급 위치(빨강), 공급한 위치 경로(파랑)를 따로 그린다.
// - GPS 공백(null 점)에서는 선을 끊고 잇지 않는다.
// - OSM 타일을 못 받아도 경로·위치는 그대로 보인다. 타일은 HTTPS로만 받고 미리 받아 두지 않는다.
// - 앱이 기록한 경로는 앱 snapshot에 없어서 이번 단계에서는 공급 경로만 그린다.
'use strict';

(() => {
  let map = null;
  let courseLayer = null;
  let routeLayer = null;
  let trueMarker = null;
  let errorMarker = null;
  let fitted = false;
  let tileErrors = 0;
  let segments = [[]];

  const note = (text) => { document.getElementById('map-note').textContent = text; };

  function ensureMap() {
    if (map) return;
    map = L.map('map', { zoomControl: true, attributionControl: true });
    const tiles = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; OpenStreetMap contributors',
    });
    tiles.on('tileerror', () => {
      tileErrors += 1;
      if (tileErrors === 1) note('지도 타일을 받지 못했다. 경로와 위치는 그대로 보인다.');
    });
    tiles.addTo(map);
    courseLayer = L.polyline([], { color: '#9aa0b4', weight: 6, opacity: 0.8 }).addTo(map);
    routeLayer = L.layerGroup().addTo(map);
    trueMarker = L.circleMarker([0, 0], { radius: 7, color: '#2e7d32', fillOpacity: 1 });
    errorMarker = L.circleMarker([0, 0], { radius: 5, color: '#c62828', fillOpacity: 0.8 });
    L.control.layers(null, { '공급 경로': routeLayer }).addTo(map);
    map.setView([37.5, 127.0], 13);
  }

  function drawCourse(course) {
    const points = (course && course.points) || [];
    courseLayer.setLatLngs(points.map((p) => [p[0], p[1]]));
    if (!fitted && points.length > 1) {
      map.fitBounds(courseLayer.getBounds(), { padding: [24, 24] });
      fitted = true;
    }
  }

  function drawRoute() {
    routeLayer.clearLayers();
    for (const segment of segments) {
      if (segment.length > 1) L.polyline(segment, { color: '#3d5afe', weight: 3 }).addTo(routeLayer);
    }
  }

  function addRoutePoint(lat, lon) {
    if (lat == null || lon == null) {
      // 공백: 다음 점부터 새 선분을 시작한다.
      if (segments[segments.length - 1].length > 0) segments.push([]);
      return;
    }
    segments[segments.length - 1].push([lat, lon]);
  }

  function setMarker(marker, position) {
    if (!position) {
      marker.remove();
      return;
    }
    marker.setLatLng(position);
    if (!map.hasLayer(marker)) marker.addTo(map);
  }

  Sim.register({
    shown() {
      ensureMap();
      setTimeout(() => map.invalidateSize(), 0);
    },
    reset() {
      fitted = false;
      segments = [[]];
      if (routeLayer) routeLayer.clearLayers();
    },
    snapshot(state) {
      ensureMap();
      drawCourse(state.course);
      segments = [[]];
      for (const p of state.suppliedRoute || []) addRoutePoint(p[1], p[2]);
      drawRoute();
      setMarker(trueMarker, state.position && state.position.true);
      setMarker(errorMarker, state.position && state.position.error);
    },
    event(body, { replaying }) {
      if (body.type !== 'input.batch' || replaying) return;
      // snapshot 뒤 증분만 더한다. snapshot의 경로가 이미 1..S를 담고 있다.
      const location = (body.payload.inputs || []).find((i) => i.channel === 'LOCATION');
      if (!location) return;
      const value = location.value;
      addRoutePoint(value ? value.lat : null, value ? value.lon : null);
      drawRoute();
      if (value) setMarker(errorMarker, [value.lat, value.lon]);
    },
  });
})();
