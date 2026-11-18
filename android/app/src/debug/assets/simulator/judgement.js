// 015 대시보드 결과 판정 패널(T095, web-protocol 8절).
// - execution.judged 이벤트와 snapshot.judgement를 그대로 보인다. 웹에서 다시 계산하지 않는다.
// - 요약(통과·실패·일부 판정 불가·비교 안 함·기대 결과 없음), 최초 불일치, 항목별 결과 표.
'use strict';

(() => {
  const root = () => document.getElementById('judgement');
  const STATUS = {
    PASSED: '모두 통과',
    FAILED: '실패 있음',
    PARTIAL: '일부 판정 불가',
    NOT_COMPARED: '비교 안 함',
    NO_ASSERTIONS: '기대 결과 없음',
  };
  const RESULT = { PASS: '통과', FAIL: '실패', NOT_EVALUABLE: '판정 불가' };
  const REASON = { RUNNER_EDITED: '러너 값 변경', PREPARED_COURSE: '준비 코스 사용', CURRENT_ACCOUNT: '지금 계정 상태로 시작' };
  const FIELD = { fitness: '체력', basePaceSecPerKm: '평소 페이스', maxHeartRateBpm: '최대 심박', baseCadenceSpm: '케이던스' };

  const text = (value) => (value === null || value === undefined ? '-' : typeof value === 'string' ? value : JSON.stringify(value));

  function el(tag, attrs, ...children) {
    const node = document.createElement(tag);
    for (const [key, value] of Object.entries(attrs || {})) {
      if (key === 'text') node.textContent = value;
      else node.setAttribute(key, value);
    }
    children.forEach((child) => node.append(child));
    return node;
  }

  function reasons(comparison) {
    return (comparison && comparison.reasons ? comparison.reasons : [])
      .map((r) => (REASON[r.code] || r.code) + (r.fields && r.fields.length ? '(' + r.fields.map((f) => FIELD[f] || f).join(', ') + ')' : ''))
      .join(', ');
  }

  function render(judgement) {
    const panel = root();
    panel.replaceChildren(el('h2', { text: '결과 판정' }));
    if (!judgement) {
      panel.append(el('p', { class: 'hint', text: '실행이 끝나면 기대 결과를 항목별로 판정해 여기에 보인다.' }));
      return;
    }
    panel.append(el('p', { class: 'judgement-' + judgement.status.toLowerCase(), text: STATUS[judgement.status] || judgement.status }));
    if (judgement.status === 'NOT_COMPARED') {
      panel.append(el('p', { class: 'hint', text: '기대 결과와 비교하지 않았다: ' + reasons(judgement.comparison) }));
      return;
    }
    const first = judgement.firstMismatch;
    if (first) {
      panel.append(el('p', { class: 'error', text: '최초 불일치 ' + Sim.formatTime(first.atMs) + ' · ' + first.id + ' · 기대 ' + text(first.expected) + ' · 실제 ' + text(first.actual) }));
    }
    const rows = (judgement.items || []).map((item) =>
      el(
        'tr',
        { class: 'result-' + item.result.toLowerCase() },
        el('td', { text: RESULT[item.result] || item.result }),
        el('td', { text: item.id }),
        el('td', { text: text(item.expected) }),
        el('td', { text: text(item.actual) }),
        el('td', { text: item.result === 'PASS' ? '' : item.reason || '' }),
      ),
    );
    const head = el('tr', {}, ...['결과', '항목', '기대', '실제', '이유'].map((h) => el('th', { text: h })));
    panel.append(el('table', { class: 'judgement' }, el('thead', {}, head), el('tbody', {}, ...rows)));
  }

  Sim.register({
    shown() {
      render(null);
    },
    reset() {
      render(null);
    },
    snapshot(snapshot) {
      render(snapshot.judgement || null);
    },
    event(body) {
      if (body.type === 'execution.judged') render(body.payload);
    },
  });
})();
