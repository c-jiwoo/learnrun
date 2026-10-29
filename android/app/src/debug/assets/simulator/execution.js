// 015 대시보드 실행 패널(T096, FR-028, web-protocol 8절).
// - GET /scenarios로 앱에 든 시나리오를 받아 고르고, 배속을 골라 실행을 시작·중단한다.
// - 앱 버튼과 같은 검사를 앱이 한다. 거절 이유(실행 중·로그인 전·본 앱 달리기 중 등)를 그대로 보인다.
// - 웹에서 시작한 실행은 늘 테스트 저장 공간과 시나리오 러너 값이다. 러너 편집·저장 공간 선택은 앱에서 한다.
// - 연결이 끊겨 응답을 못 받은 명령은 다시 보내지 않는다.
'use strict';

(() => {
  const root = () => document.getElementById('execution');
  const pending = new Map();
  let built = false;
  let resultEl = null;
  let scenarioSel = null;
  let speedSel = null;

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

  function show(message, cls) {
    resultEl.textContent = message;
    resultEl.className = cls || 'hint';
  }

  function send(type, payload, label) {
    const requestId = Sim.sendExecution(type, payload);
    if (!requestId) {
      show(label + ' 보내지 못함: 연결이 없다', 'error');
      return;
    }
    pending.set(requestId, label);
    show(label + ' 보냄', 'hint');
  }

  async function loadScenarios() {
    try {
      const body = await Sim.fetchJson('/scenarios');
      scenarioSel.replaceChildren(
        ...(body.scenarios || []).map((s) => el('option', { value: s.name, text: s.displayName ? s.name + ' · ' + s.displayName : s.name })),
      );
    } catch (error) {
      show('시나리오 목록을 받지 못했다: ' + error.message, 'error');
    }
  }

  function build() {
    scenarioSel = el('select', { id: 'exec-scenario' });
    speedSel = el('select', { id: 'exec-speed' }, ...[1, 10, 60].map((s) => el('option', { value: String(s), text: s + 'x' })));
    speedSel.value = '10';
    resultEl = el('p', { class: 'hint' });
    root().append(
      el('h2', { text: '실행' }),
      el(
        'div',
        { class: 'controls' },
        el(
          'div',
          { class: 'row' },
          el('label', { for: 'exec-scenario', text: '시나리오' }),
          scenarioSel,
          el('label', { for: 'exec-speed', text: '배속' }),
          speedSel,
          el('button', { type: 'button', onclick: () => send('execution.start', { scenario: scenarioSel.value, speed: Number(speedSel.value) }), text: '실행 시작' }),
          el('button', { type: 'button', onclick: () => send('execution.stop', {}), text: '중단' }),
        ),
      ),
      el('p', { class: 'hint', text: '웹에서 시작한 실행은 테스트 저장 공간과 시나리오 러너 값을 쓴다. 러너 값 편집은 앱에서 한다.' }),
      resultEl,
    );
    built = true;
  }

  function onResult(payload) {
    const label = pending.get(payload.requestId);
    if (!label) return;
    pending.delete(payload.requestId);
    if (payload.status === 'APPLIED') {
      show(label + ' 접수', 'hint');
      return;
    }
    const reasons = (payload.errors || []).map((e) => e.code + ' ' + e.message).join(', ');
    show(label + ' 거절: ' + reasons, 'error');
  }

  Sim.register({
    shown() {
      if (!built) build();
      loadScenarios();
    },
    message(body) {
      if (body.type === 'command.result') onResult(body.payload || {});
    },
    disconnected() {
      if (pending.size) show('연결이 끊겨 실행 명령의 응답을 받지 못했다. 다시 보내지 않는다. 재접속 뒤 상태로 확인한다', 'error');
      pending.clear();
    },
  });
})();
