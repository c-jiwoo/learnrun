// 015 대시보드 상태·로그 패널(T052, web-protocol 5절).
// - 시나리오·seed·재생 상태·배속·가상 경과 시간, 앱 달리기 상태·거리·구간·인터벌·피로·워치 상태를 보인다.
// - 쓰지 않는 기능은 미사용(UNUSED), 미구현 샘플 검증은 SAMPLE로 표시한다.
// - 저장 공간(TEST·REFLECT)·시작 상태·시작한 곳을 보인다. 본 앱 반영(REFLECT)은 운영 계정에 기록하므로 경고 색이다(T109).
// - 입력 묶음을 뺀 이벤트를 가상 시각·순서와 함께 누적 로그로 보인다. 재접속하면 전체 누적 로그를 다시 그린다.
'use strict';

(() => {
  const statusEl = () => document.getElementById('status');
  const logEl = () => document.getElementById('log');
  let state = null;
  let fatigueSignals = 0;
  let watch = '미사용';

  const text = (value, fallback = '-') => (value === null || value === undefined ? fallback : String(value));

  function row(dl, label, value) {
    const dt = document.createElement('dt');
    dt.textContent = label;
    const dd = document.createElement('dd');
    if (value instanceof Node) dd.appendChild(value); else dd.textContent = value;
    dl.append(dt, dd);
  }

  function capabilityTags(capabilities) {
    const span = document.createElement('span');
    for (const [feature, level] of Object.entries(capabilities || {})) {
      const tag = document.createElement('span');
      tag.className = 'tag ' + level.toLowerCase();
      tag.textContent = feature + (level === 'UNUSED' ? ' 미사용' : level === 'SAMPLE' ? ' SAMPLE' : '');
      span.appendChild(tag);
    }
    return span;
  }

  const STORAGE = { TEST: '테스트', REFLECT: '본 앱에 반영' };
  const START = { SCENARIO: '시나리오 초기 상태', CURRENT_ACCOUNT: '지금 계정 상태' };
  const ORIGIN = { APP: '앱', WEB: '웹' };

  function storage(mode) {
    const span = document.createElement('span');
    span.textContent = STORAGE[mode] || text(mode);
    if (mode === 'REFLECT') span.className = 'warn';
    return span;
  }

  function render() {
    const el = statusEl();
    el.replaceChildren();
    if (!state) return;
    const h = document.createElement('h2');
    h.textContent = state.scenario ? state.scenario.name : '실행 없음';
    const dl = document.createElement('dl');
    dl.className = 'grid';
    const playback = state.playback || {};
    const run = state.run || {};
    row(dl, 'seed', text(state.scenario && state.scenario.seed));
    row(dl, '저장 공간', storage(state.storageMode));
    row(dl, '시작 상태', START[state.startState] || text(state.startState));
    row(dl, '시작한 곳', ORIGIN[state.origin] || text(state.origin));
    row(dl, '재생', text(playback.state) + ' · ' + text(playback.speed) + 'x');
    row(dl, '가상 시간', Sim.formatTime(playback.virtualAtMs || 0) + (state.scenario ? ' / ' + Sim.formatTime(state.scenario.endAtMs) : ''));
    row(dl, '앱 달리기', text(run.runState, '없음') + (run.pauseKind ? ' (' + run.pauseKind + ')' : '') + (run.signalLost ? ' · GPS 신호 없음' : ''));
    row(dl, '거리', run.distanceMeters != null ? (run.distanceMeters / 1000).toFixed(2) + ' km' : '-');
    row(dl, '구간', run.currentSplitIndex != null ? (run.currentSplitIndex + 1) + '번째 km' : '-');
    row(dl, '페이스 상태', text(run.paceState));
    row(dl, '인터벌', state.capabilities && state.capabilities.interval === 'UNUSED' ? '미사용' : text(run.policy));
    row(dl, '피로', state.capabilities && state.capabilities.fatigue === 'UNUSED' ? '미사용' : fatigueSignals + '건');
    row(dl, '워치', state.capabilities && state.capabilities.watch === 'UNUSED' ? '미사용' : watch);
    row(dl, '기능', capabilityTags(state.capabilities));
    el.append(h, dl);
  }

  function describe(body) {
    const p = body.payload || {};
    switch (body.type) {
      case 'run.event': return p.type + (p.action ? ' ' + p.action + (p.succeeded ? '' : ' 실패: ' + text(p.error)) : '');
      case 'coaching.decision': return p.outcome === 'SPOKEN' ? '발화: ' + p.text : '생략: ' + p.reason;
      case 'source.changed': return p.kind + ' ' + p.eventId + ' ' + p.payload;
      case 'execution.finished': return '실행 ' + p.state + (p.message ? ': ' + p.message : '');
      default: return '';
    }
  }

  function appendLog(body) {
    if (body.type === 'input.batch' || body.type === 'engine.changed') return;
    const li = document.createElement('li');
    const time = document.createElement('span');
    time.className = 'time';
    time.textContent = Sim.formatTime(body.virtualAtMs) + ' #' + body.order;
    const type = document.createElement('span');
    type.className = 'type';
    type.textContent = body.type;
    const detail = document.createElement('span');
    detail.textContent = describe(body);
    li.append(time, type, detail);
    logEl().appendChild(li);
  }

  Sim.register({
    reset() {
      state = null;
      fatigueSignals = 0;
      watch = '미사용';
      logEl().replaceChildren();
      render();
    },
    snapshot(snapshot) {
      state = snapshot;
      render();
    },
    event(body) {
      appendLog(body);
      if (!state) return;
      const p = body.payload || {};
      if (body.type === 'engine.changed') {
        state.run = p;
        state.playback = Object.assign({}, state.playback, { virtualAtMs: body.virtualAtMs });
      } else if (body.type === 'run.event' && /Fatigue/i.test(p.detail || '')) {
        fatigueSignals += 1;
      } else if (body.type === 'source.changed' && /Watch/.test(p.payload || '')) {
        watch = p.kind === 'STARTED' ? '연결 끊김' : '연결됨';
      } else if (body.type === 'execution.finished') {
        state.playback = Object.assign({}, state.playback, { state: p.state });
      }
      render();
    },
  });
})();
