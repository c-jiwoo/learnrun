// 015 대시보드 코스 패널(T072, spec US3, web-protocol 3절 course.save).
// - 기본 코스 3종·저장한 코스 중 하나를 고르거나 GPX를 불러와 다음 실행에 쓸 코스 초안을 만든다.
// - 저장 전에 경로·총거리·고도·반복을 미리 보고, 구간별 고도·풍향·풍속·GPS 오차·끊김을 편집한다.
// - 저장은 course.save 하나로 보내고 앱이 코스 전체를 다시 검증한다. 거절되면 이유를 항목별로 보이고 저장된 코스는 그대로다.
// - 지금 재생 중인 실행은 바뀌지 않는다. 앱 화면에서 "웹에서 준비한 코스 사용"을 켜고 다음 실행을 시작한다.
'use strict';

(() => {
  const root = () => document.getElementById('course');
  const R = 6371000;
  let draft = null;
  let warnings = [];
  let defaults = [];
  let saved = [];
  let next = null;
  let pending = new Map();
  let map = null;
  let layer = null;
  let built = false;

  function el(tag, attrs, ...children) {
    const node = document.createElement(tag);
    for (const [key, value] of Object.entries(attrs || {})) {
      if (key === 'onclick') node.addEventListener('click', value);
      else if (key === 'onchange') node.addEventListener('change', value);
      else if (key === 'text') node.textContent = value;
      else node.setAttribute(key, value);
    }
    children.forEach((child) => node.append(child));
    return node;
  }

  // 앱(Geo.distanceMeters)과 같은 haversine. 미리보기용이고 저장할 때 앱이 다시 계산한다.
  function distance(a, b) {
    const p1 = (a.lat * Math.PI) / 180;
    const p2 = (b.lat * Math.PI) / 180;
    const dp = p2 - p1;
    const dl = ((b.lon - a.lon) * Math.PI) / 180;
    const h = Math.sin(dp / 2) ** 2 + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) ** 2;
    return 2 * R * Math.asin(Math.sqrt(h));
  }

  function lap(points) {
    let total = 0;
    for (let i = 1; i < points.length; i += 1) total += distance(points[i - 1], points[i]);
    return total;
  }

  function show(id, text, cls) {
    const node = document.getElementById(id);
    if (!node) return;
    node.textContent = text || '';
    node.className = cls || '';
  }

  function copy(course) {
    const { warnings: _, totalDistanceMeters: __, ...rest } = JSON.parse(JSON.stringify(course));
    return rest;
  }

  function choose(course, from) {
    draft = copy(course);
    warnings = [];
    show('course-result', from + ' 코스를 불러왔다');
    render();
  }

  async function refresh() {
    try {
      const body = await Sim.fetchJson('/courses');
      defaults = body.defaults || [];
      saved = body.saved || [];
      next = body.next;
      renderPicker();
    } catch (e) {
      show('course-result', '코스 목록을 받지 못했다: ' + e.message, 'error');
    }
  }

  function renderPicker() {
    const select = document.getElementById('course-pick');
    if (!select) return;
    select.replaceChildren(el('option', { value: '', text: '코스 고르기' }));
    defaults.forEach((c, i) => select.append(el('option', { value: 'd' + i, text: '기본 · ' + c.name })));
    saved.forEach((c, i) => select.append(el('option', { value: 's' + i, text: '저장 · ' + c.name + (c.courseId === next ? ' (다음 실행)' : '') })));
  }

  function onPick(e) {
    const v = e.target.value;
    if (!v) return;
    const course = v[0] === 'd' ? defaults[Number(v.slice(1))] : saved[Number(v.slice(1))];
    if (course) choose(course, v[0] === 'd' ? '기본' : '저장한');
  }

  function onGpx(e) {
    const file = e.target.files[0];
    if (!file) return;
    file.text().then((text) => {
      const { candidates, errors } = SimGpx.parse(text);
      const box = document.getElementById('gpx-candidates');
      box.replaceChildren();
      if (errors.length) {
        // 잘못된 파일이면 지금 초안을 그대로 둔다.
        show('course-result', 'GPX를 읽지 못했다: ' + errors.join(', '), 'error');
        return;
      }
      const use = (candidate) => {
        const base = file.name.replace(/\.gpx$/i, '').replace(/[^A-Za-z0-9_-]/g, '-').slice(0, 48) || 'gpx';
        const converted = SimGpx.toCourse(candidate, { courseId: 'gpx-' + base, name: candidate.label });
        draft = converted.course;
        warnings = converted.warnings;
        show('course-result', 'GPX 경로 "' + candidate.label + '"를 불러왔다');
        box.replaceChildren();
        render();
      };
      if (candidates.length === 1) {
        use(candidates[0]);
        return;
      }
      // 여러 경로는 잇지 않고 하나를 고르게 한다.
      box.append(el('span', { text: '경로가 ' + candidates.length + '개다. 하나를 고른다: ' }));
      candidates.forEach((c) => box.append(el('button', { text: c.label + ' (' + c.points.length + '점)', onclick: () => use(c) })));
    });
    e.target.value = '';
  }

  function drawMap() {
    if (typeof L === 'undefined' || !draft) return;
    if (!map) {
      map = L.map('course-map', { zoomControl: true, attributionControl: true });
      L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '&copy; OpenStreetMap contributors' }).addTo(map);
    }
    if (layer) layer.remove();
    const line = draft.points.map((p) => [p.lat, p.lon]);
    layer = L.polyline(line, { color: '#3d5afe', weight: 3 }).addTo(map);
    map.fitBounds(layer.getBounds(), { padding: [12, 12] });
  }

  function sectionRow(section, index) {
    const cell = (key, type) => {
      const input = el('input', { type: type || 'number', step: 'any', value: String(section[key]) });
      input.addEventListener('change', () => {
        section[key] = type === 'text' ? input.value.trim() : Number(input.value);
        renderSummary();
      });
      return el('td', {}, input);
    };
    const outage = el('input', { type: 'checkbox' });
    outage.checked = section.gpsOutage;
    outage.addEventListener('change', () => { section.gpsOutage = outage.checked; });
    return el('tr', {},
      cell('sectionId', 'text'), cell('fromMeters'), cell('toMeters'), cell('fromAltitudeMeters'), cell('toAltitudeMeters'),
      cell('windFromDegrees'), cell('windMps'), cell('gpsErrorMeters'), el('td', {}, outage),
      el('td', {}, el('button', { text: '삭제', onclick: () => { draft.sections.splice(index, 1); render(); } })),
    );
  }

  function addSection() {
    const total = lap(draft.points);
    const last = draft.sections[draft.sections.length - 1];
    const from = last ? last.toMeters : 0;
    const to = Math.min(total, from + 500);
    const altitude = last ? last.toAltitudeMeters : draft.points[0].altitudeMeters;
    draft.sections.push({
      sectionId: 's' + (draft.sections.length + 1),
      fromMeters: Math.round(from * 10) / 10,
      toMeters: Math.round(to * 10) / 10,
      fromAltitudeMeters: altitude,
      toAltitudeMeters: altitude,
      windFromDegrees: 0,
      windMps: 0,
      gpsErrorMeters: 0,
      gpsOutage: false,
    });
    render();
  }

  function renderSummary() {
    if (!draft) return;
    const total = lap(draft.points);
    const altitudes = draft.points.map((p) => p.altitudeMeters);
    const text =
      '한 바퀴 ' + (total / 1000).toFixed(3) + 'km × ' + draft.repeatCount + '회 = ' + ((total * draft.repeatCount) / 1000).toFixed(2) + 'km · ' +
      '고도 ' + Math.min(...altitudes).toFixed(1) + '~' + Math.max(...altitudes).toFixed(1) + 'm · 점 ' + draft.points.length + '개 · 구간 ' + draft.sections.length + '개';
    show('course-summary', text);
  }

  function render() {
    const body = document.getElementById('course-draft');
    body.replaceChildren();
    if (!draft) {
      body.append(el('p', { class: 'hint', text: '기본 코스를 고르거나 GPX를 불러온다.' }));
      return;
    }
    const id = el('input', { type: 'text', value: draft.courseId });
    id.addEventListener('change', () => { draft.courseId = id.value.trim(); });
    const name = el('input', { type: 'text', value: draft.name });
    name.addEventListener('change', () => { draft.name = name.value.trim(); });
    const repeat = el('input', { type: 'number', min: '1', max: '1000', step: '1', value: String(draft.repeatCount) });
    repeat.addEventListener('change', () => { draft.repeatCount = Number(repeat.value); renderSummary(); });
    const table = el('table', { class: 'sections' },
      el('tr', {}, ...['id', '시작 m', '끝 m', '시작 고도', '끝 고도', '풍향°', '풍속 m/s', 'GPS 오차 m', '끊김', ''].map((h) => el('th', { text: h }))),
      ...draft.sections.map(sectionRow),
    );
    body.append(
      el('div', { class: 'row' }, el('span', { text: 'courseId' }), id, el('span', { text: '이름' }), name, el('span', { text: '반복' }), repeat),
      el('p', { id: 'course-summary' }),
      ...warnings.map((w) => el('p', { class: 'warn', text: w })),
      el('div', { id: 'course-map' }),
      el('h2', { text: '구간 설정' }),
      table,
      el('div', { class: 'row' },
        el('button', { text: '구간 추가', onclick: addSection }),
        el('button', { text: '다음 실행 코스로 저장', onclick: save }),
      ),
    );
    renderSummary();
    drawMap();
  }

  function save() {
    if (!draft) return;
    const requestId = Sim.sendCourse('course.save', { course: draft });
    if (!requestId) {
      show('course-result', '연결이 없어 저장하지 못했다', 'error');
      return;
    }
    pending.set(requestId, draft.name);
    show('course-result', '저장 요청을 보냈다');
  }

  function onResult(payload) {
    if (!pending.has(payload.requestId)) return;
    const label = pending.get(payload.requestId);
    pending.delete(payload.requestId);
    if (payload.status === 'APPLIED') {
      const course = payload.course || {};
      warnings = (course.warnings || []).map((w) => w.message);
      show('course-result', label + ' 저장 완료. 앱에서 "웹에서 준비한 코스 사용"을 켜고 다음 실행을 시작한다', '');
      refresh();
      render();
    } else {
      // 거절되면 저장된 코스는 그대로다. 초안은 고칠 수 있게 남긴다.
      const reasons = (payload.errors || []).map((e) => e.code + ' ' + e.path + ' ' + e.message).join('\n');
      show('course-result', label + ' 저장 거절:\n' + reasons, 'error');
    }
  }

  function build() {
    const panel = root();
    panel.classList.add('controls');
    const pick = el('select', { id: 'course-pick', onchange: onPick });
    const gpx = el('input', { type: 'file', accept: '.gpx,application/gpx+xml', onchange: onGpx });
    panel.replaceChildren(
      el('h2', { text: '다음 실행 코스' }),
      el('div', { class: 'row' }, pick, el('span', { text: 'GPX' }), gpx),
      el('div', { class: 'row', id: 'gpx-candidates' }),
      el('pre', { id: 'course-result' }),
      el('div', { id: 'course-draft' }),
    );
    built = true;
    render();
  }

  Sim.register({
    shown() {
      if (!built) build();
      refresh();
    },
    replayed() {
      refresh();
    },
    message(body) {
      if (body.type === 'command.result') onResult(body.payload || {});
    },
    disconnected() {
      if (pending.size) show('course-result', '연결이 끊겨 저장 결과를 받지 못했다. 다시 보내지 않는다. 재접속 뒤 코스 목록에서 확인한다', 'error');
      pending = new Map();
    },
  });
})();
