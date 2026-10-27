// 015 GPX 가져오기(T071, scenario-format "파일·GPX·호환성").
// - DOMParser로 읽고 trkseg와 rte를 각각 후보 경로로 뽑는다. 여러 후보면 하나를 고르게 하고 임의로 잇지 않는다.
// - 시간 필드는 읽지 않는다. 재생 속도는 러너 설정을 따른다.
// - DOCTYPE·ENTITY 같은 외부 선언, XML 오류, 잘못된 좌표, 점 2개 미만은 거절한다.
// - 고도(ele)가 없는 점은 0m로 가져오고 경고를 남긴다. 앱이 같은 코스 JSON을 다시 검증한다.
'use strict';

const SimGpx = (() => {
  const MAX_BYTES = 1024 * 1024;

  function children(node, name) {
    return Array.from(node.childNodes || []).filter((c) => c.nodeType === 1 && (c.localName || c.nodeName) === name);
  }

  function readPoints(nodes, label, errors) {
    const points = [];
    nodes.forEach((node, i) => {
      const lat = Number(node.getAttribute('lat'));
      const lon = Number(node.getAttribute('lon'));
      if (node.getAttribute('lat') === null || !Number.isFinite(lat) || lat < -90 || lat > 90) {
        errors.push(label + ' ' + (i + 1) + '번째 점의 위도가 잘못됐다');
        return;
      }
      if (node.getAttribute('lon') === null || !Number.isFinite(lon) || lon < -180 || lon > 180) {
        errors.push(label + ' ' + (i + 1) + '번째 점의 경도가 잘못됐다');
        return;
      }
      const ele = children(node, 'ele')[0];
      const altitude = ele ? Number(ele.textContent.trim()) : null;
      points.push({ lat, lon, altitudeMeters: Number.isFinite(altitude) ? altitude : null });
    });
    return points;
  }

  /**
   * GPX 텍스트 → { candidates: [{ label, points }], errors }.
   * errors가 있으면 후보를 쓰지 않는다. 후보마다 점이 2개 이상이다.
   */
  function parse(text, parser) {
    const errors = [];
    if (new Blob([text]).size > MAX_BYTES) return { candidates: [], errors: ['GPX는 1MiB 이하여야 한다'] };
    if (/<!DOCTYPE|<!ENTITY/i.test(text)) return { candidates: [], errors: ['외부 선언(DOCTYPE·ENTITY)이 있는 GPX는 읽지 않는다'] };
    const doc = (parser || new DOMParser()).parseFromString(text, 'application/xml');
    if (doc.getElementsByTagName('parsererror').length > 0) return { candidates: [], errors: ['XML 형식이 잘못됐다'] };
    const root = doc.documentElement;
    if (!root || (root.localName || root.nodeName) !== 'gpx') return { candidates: [], errors: ['gpx 문서가 아니다'] };

    const candidates = [];
    children(root, 'trk').forEach((trk, t) => {
      const name = (children(trk, 'name')[0] || {}).textContent || '트랙 ' + (t + 1);
      children(trk, 'trkseg').forEach((seg, s) => {
        const label = name.trim() + ' 구간 ' + (s + 1);
        candidates.push({ label, points: readPoints(children(seg, 'trkpt'), label, errors) });
      });
    });
    children(root, 'rte').forEach((rte, r) => {
      const label = ((children(rte, 'name')[0] || {}).textContent || '경로 ' + (r + 1)).trim();
      candidates.push({ label, points: readPoints(children(rte, 'rtept'), label, errors) });
    });
    const usable = candidates.filter((c) => c.points.length >= 2);
    candidates.filter((c) => c.points.length < 2).forEach((c) => errors.push(c.label + ': 점이 2개 미만이다'));
    if (candidates.length === 0) errors.push('trkseg나 rte 경로가 없다');
    return { candidates: errors.length ? [] : usable, errors };
  }

  /** 후보 하나 → 코스 JSON과 경고. 반복하려면 첫 점과 끝 점이 같아야 한다(앱이 검사한다). */
  function toCourse(candidate, options) {
    const warnings = [];
    let missing = 0;
    const points = candidate.points.map((p) => {
      if (p.altitudeMeters === null) missing += 1;
      return { lat: p.lat, lon: p.lon, altitudeMeters: p.altitudeMeters === null ? 0 : p.altitudeMeters };
    });
    if (missing > 0) warnings.push('고도 없는 점 ' + missing + '개를 0m 평지로 가져왔다. 구간 고도로 고칠 수 있다');
    const course = {
      courseId: options.courseId,
      revision: 1,
      name: options.name || candidate.label,
      points,
      repeatCount: options.repeatCount || 1,
      sections: [],
    };
    return { course, warnings };
  }

  return { parse, toCourse };
})();
