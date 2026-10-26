// 015 대시보드 조작 패널(T065, web-protocol 3·4절).
// - 페이스·심박·케이던스 지정과 자동 복귀, 피로 곡선, 달리기·걷기·멈춤, GPS·워치 끊김과 복구, 배터리, 배속·일시정지를 보낸다.
// - 값 검증은 앱이 한다. 여기서는 입력 칸을 숫자로 바꿔 보내기만 하고, 결과(QUEUED/APPLIED/REJECTED)와 거절 이유를 그대로 보인다.
// - 연결이 끊겨 응답을 못 받은 명령은 다시 보내지 않는다. 재접속 뒤 누적 로그의 command.result로 결과를 확인한다.
// - 시각 입력(초)은 가상 경과 시간이다. 비워 두면 다음 입력 경계에 적용한다.
'use strict';

(() => {
  const root = () => document.getElementById('controls');
  // requestId → 보낸 명령 설명. 결과가 오면 지운다.
  const pending = new Map();
  const outages = new Set();
  let resultsEl = null;
  let outageEl = null;
  let built = false;

  function el(tag, attrs, ...children) {
    const node = document.createElement(tag);
    for (const [key, value] of Object.entries(attrs || {})) {
      if (key === 'onclick') node.addEventListener('click', value);
      else if (key === 'text') node.textContent = value;
      else node.setAttribute(key, value);
    }
    children.forEach((child) => node.append(child));
    return node;
  }

  const input = (id, attrs) => el('input', Object.assign({ id, type: 'number', step: 'any' }, attrs || {}));
  const value = (id) => document.getElementById(id).value.trim();
  const number = (id) => (value(id) === '' ? null : Number(value(id)));
  // 초 입력을 가상 ms로. 비면 null이다.
  const ms = (id) => (number(id) === null ? null : Math.round(number(id) * 1000));

  function send(type, payload, label) {
    const requestId = Sim.send(type, payload);
    if (!requestId) {
      addResult('lost', label + ' 보내지 못함: 연결이 없다');
      return;
    }
    pending.set(requestId, label);
    addResult('queued', label + ' 보냄');
  }

  function addResult(cls, text) {
    if (!resultsEl) return;
    const li = el('li', { class: cls, text });
    resultsEl.prepend(li);
    while (resultsEl.children.length > 200) resultsEl.lastChild.remove();
  }

  function onResult(payload) {
    const label = pending.get(payload.requestId) || payload.requestId || '명령';
    // QUEUED는 아직 적용 전이다. 최종 결과가 같은 requestId로 다시 온다.
    if (payload.status !== 'QUEUED') pending.delete(payload.requestId);
    const where = payload.appliedAtMs != null ? ' @' + Sim.formatTime(payload.appliedAtMs) + ' #' + payload.appliedOrder : '';
    const reasons = (payload.errors || []).map((e) => e.code + ' ' + e.path + ' ' + e.message).join(', ');
    const change = payload.noChange ? ' (변화 없음)' : '';
    addResult(payload.status.toLowerCase(), label + ' ' + payload.status + where + change + (reasons ? ': ' + reasons : ''));
  }

  function overrideRow(field, label, unit) {
    const id = 'ctl-' + field;
    return el('div', { class: 'row' },
      el('span', { text: label }), input(id), el('span', { text: unit }),
      el('button', {
        text: '지정',
        onclick: () => send('runner.override', { field, value: number(id), fault: document.getElementById('ctl-fault').checked }, label + ' 지정'),
      }),
      el('button', { text: '자동', onclick: () => send('runner.override', { field, value: null, fault: false }, label + ' 자동 복귀') }),
    );
  }

  function renderOutages() {
    if (!outageEl) return;
    outageEl.replaceChildren();
    if (outages.size === 0) outageEl.append(el('span', { class: 'hint', text: '진행 중인 끊김 없음' }));
    for (const id of outages) {
      outageEl.append(el('button', { text: id + ' 복구', onclick: () => send('source.restore', { outageId: id }, id + ' 복구') }));
    }
  }

  function build() {
    const panel = root();
    panel.classList.add('controls');
    panel.replaceChildren(el('h2', { text: '조작' }));

    panel.append(el('fieldset', {},
      el('legend', { text: '재생' }),
      el('div', { class: 'row' },
        ...[1, 10, 60].map((speed) => el('button', { text: speed + 'x', onclick: () => send('playback.speed', { speed }, '배속 ' + speed + 'x') })),
        el('button', { text: '일시정지', onclick: () => send('playback.pause', {}, '일시정지') }),
        el('button', { text: '재개', onclick: () => send('playback.resume', {}, '재개') }),
        el('button', {
          text: '내보내기',
          onclick: () => Sim.exportExecution().then(() => addResult('applied', '내보내기 완료')).catch((e) => addResult('rejected', '내보내기 실패: ' + e.message)),
        }),
      ),
    ));

    panel.append(el('fieldset', {},
      el('legend', { text: '러너' }),
      overrideRow('pace', '페이스', '초/km'),
      overrideRow('heartRate', '심박', 'bpm'),
      overrideRow('cadence', '케이던스', 'spm'),
      el('div', { class: 'row' }, el('label', {}, el('input', { id: 'ctl-fault', type: 'checkbox' }), ' 오류 값(fault)으로 보내기')),
      el('div', { class: 'row' },
        ...['RUN', 'WALK', 'STOP'].map((state) => el('button', {
          text: { RUN: '달리기', WALK: '걷기', STOP: '멈춤' }[state],
          onclick: () => {
            const payload = { state };
            if (state === 'WALK') {
              if (number('ctl-walk-pace') !== null) payload.walkPaceSecPerKm = number('ctl-walk-pace');
              if (number('ctl-walk-cadence') !== null) payload.walkCadenceSpm = number('ctl-walk-cadence');
            }
            send('runner.movement', payload, '이동 ' + state);
          },
        })),
        el('span', { text: '걷기' }), input('ctl-walk-pace', { placeholder: '초/km' }), input('ctl-walk-cadence', { placeholder: 'spm' }),
      ),
    ));

    panel.append(el('fieldset', {},
      el('legend', { text: '피로 곡선' }),
      el('div', { class: 'row' },
        el('label', {}, el('input', { id: 'ctl-curve-on', type: 'checkbox', checked: 'checked' }), ' 사용'),
        el('span', { text: '시작(초)' }), input('ctl-curve-start'),
        el('span', { text: '길이(초)' }), input('ctl-curve-duration'),
      ),
      el('div', { class: 'row' },
        el('span', { text: '끝 페이스' }), input('ctl-curve-pace'),
        el('span', { text: '끝 심박' }), input('ctl-curve-hr'),
        el('span', { text: '끝 케이던스' }), input('ctl-curve-cadence', { placeholder: '비우면 유지' }),
        el('button', {
          text: '적용',
          onclick: () => send('runner.fatigue', {
            curve: {
              enabled: document.getElementById('ctl-curve-on').checked,
              startAtMs: ms('ctl-curve-start'),
              durationMs: ms('ctl-curve-duration'),
              endPaceSecPerKm: number('ctl-curve-pace'),
              endHeartRateBpm: number('ctl-curve-hr'),
              endCadenceSpm: number('ctl-curve-cadence'),
            },
          }, '피로 곡선'),
        }),
      ),
    ));

    let outageSeq = 0;
    const outageRow = (kind, label) => {
      const prefix = 'ctl-' + kind.toLowerCase();
      return el('div', { class: 'row' },
        el('span', { text: label }),
        el('span', { text: '시각(초)' }), input(prefix + '-at', { placeholder: '지금' }),
        el('span', { text: '길이(초)' }), input(prefix + '-duration', { value: '30' }),
        el('button', {
          text: '끊기',
          onclick: () => {
            const outageId = kind.toLowerCase() + '-web-' + Date.now().toString(36) + '-' + (++outageSeq);
            const payload = { kind, outageId, durationMs: ms(prefix + '-duration') };
            if (ms(prefix + '-at') !== null) payload.atMs = ms(prefix + '-at');
            send('source.outage', payload, label + ' 끊김 ' + outageId);
          },
        }),
      );
    };
    outageEl = el('div', { class: 'row' });
    panel.append(el('fieldset', {},
      el('legend', { text: '신호' }),
      outageRow('GPS', 'GPS'),
      outageRow('WATCH', '워치'),
      outageEl,
    ));

    const target = el('select', { id: 'ctl-battery-target' }, el('option', { value: 'PHONE', text: '휴대폰' }), el('option', { value: 'WATCH', text: '워치' }));
    panel.append(el('fieldset', {},
      el('legend', { text: '배터리' }),
      el('div', { class: 'row' },
        target, input('ctl-battery-percent', { min: '0', max: '100', step: '1', placeholder: '%' }),
        el('span', { text: '시각(초)' }), input('ctl-battery-at', { placeholder: '지금' }),
        el('span', { text: '길이(초)' }), input('ctl-battery-duration', { placeholder: '유지' }),
        el('button', {
          text: '설정',
          onclick: () => {
            const payload = { target: value('ctl-battery-target'), percent: number('ctl-battery-percent') };
            if (ms('ctl-battery-at') !== null) payload.atMs = ms('ctl-battery-at');
            if (ms('ctl-battery-duration') !== null) payload.durationMs = ms('ctl-battery-duration');
            send('source.battery', payload, '배터리 ' + payload.target + ' ' + payload.percent + '%');
          },
        }),
      ),
    ));

    resultsEl = el('ol', { class: 'results' });
    panel.append(el('h2', { text: '명령 결과' }), resultsEl);
    built = true;
    renderOutages();
  }

  // source.changed payload는 이벤트 toString이다. 끊김 id만 읽는다.
  function trackOutage(payload) {
    const id = (/outageId=([^,)]+)/.exec(payload.payload || '') || [])[1];
    if (!id) return;
    const start = /^(GpsOutage|WatchDisconnect)/.test(payload.payload);
    if (payload.kind === 'STARTED' && start) outages.add(id);
    else outages.delete(id);
    renderOutages();
  }

  Sim.register({
    shown() {
      if (!built) build();
    },
    reset() {
      if (!built) build();
      outages.clear();
      resultsEl.replaceChildren();
      renderOutages();
    },
    snapshot(snapshot) {
      const sources = snapshot.sources || {};
      [...(sources.gpsOutages || []), ...(sources.watchDisconnects || [])].forEach((id) => outages.add(id));
      renderOutages();
    },
    event(body) {
      if (body.type === 'command.result') onResult(body.payload || {});
      else if (body.type === 'source.changed') trackOutage(body.payload || {});
    },
    // 스트림에 쌓이지 않은 응답(실행 없음·끝난 뒤).
    message(body) {
      if (body.type === 'command.result') onResult(body.payload || {});
    },
    disconnected() {
      for (const [requestId, label] of pending) addResult('lost', label + ' 응답 못 받음(' + requestId.slice(0, 8) + '): 다시 보내지 않는다. 재접속 뒤 로그에서 확인한다');
      pending.clear();
    },
  });
})();
