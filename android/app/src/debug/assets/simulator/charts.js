// 015 대시보드 차트(T051, web-protocol 5절).
// - x축은 가상 경과 시간(초)이다.
// - 페이스·심박 각각 공급한 값(입력)과 앱이 계산한 값(engine.changed)을 다른 색·범례로 나눈다.
// - null은 0으로 그리지 않고 공백으로 둔다(spanGaps 끔).
// - 화면은 실제 1초에 한 번만 다시 그린다. 값은 버리지 않는다.
'use strict';

(() => {
  const SUPPLIED = '#3d5afe';
  const COMPUTED = '#ef6c00';
  const series = {
    pace: { t: [], supplied: [], computed: [] },
    heart: { t: [], supplied: [], computed: [] },
  };
  let paceChart = null;
  let heartChart = null;
  let dirty = false;

  function chart(el, title, unit, invert) {
    const width = Math.max(320, el.clientWidth || 600);
    return new uPlot(
      {
        title,
        width,
        height: 200,
        scales: { x: { time: false }, y: invert ? { dir: -1 } : {} },
        axes: [
          { label: '가상 시간', values: (u, ticks) => ticks.map((s) => Sim.formatTime(s * 1000)) },
          { label: unit },
        ],
        series: [
          {},
          { label: '공급 입력', stroke: SUPPLIED, spanGaps: false },
          { label: '앱 계산', stroke: COMPUTED, spanGaps: false },
        ],
      },
      [[], [], []],
      el,
    );
  }

  function ensureCharts() {
    if (paceChart) return;
    paceChart = chart(document.getElementById('pace-chart'), '페이스', '초/km', true);
    heartChart = chart(document.getElementById('heart-chart'), '심박', 'bpm', false);
  }

  // 같은 가상 초의 값은 한 칸에 모은다. 없는 쪽은 null(공백)이다.
  function put(target, seconds, key, value) {
    const last = target.t.length - 1;
    if (last >= 0 && target.t[last] === seconds) {
      target[key][last] = value;
      return;
    }
    target.t.push(seconds);
    target.supplied.push(key === 'supplied' ? value : null);
    target.computed.push(key === 'computed' ? value : null);
  }

  function redraw() {
    if (!dirty || !paceChart) return;
    dirty = false;
    paceChart.setData([series.pace.t, series.pace.supplied, series.pace.computed]);
    heartChart.setData([series.heart.t, series.heart.supplied, series.heart.computed]);
  }

  setInterval(redraw, 1000);

  Sim.register({
    shown() { ensureCharts(); },
    reset() {
      for (const s of Object.values(series)) { s.t.length = 0; s.supplied.length = 0; s.computed.length = 0; }
      dirty = true;
    },
    event(body) {
      const seconds = Math.floor(body.virtualAtMs / 1000);
      if (body.type === 'input.batch') {
        for (const input of body.payload.inputs || []) {
          if (input.channel === 'LOCATION') {
            const speed = input.value ? input.value.speedMps : null;
            put(series.pace, seconds, 'supplied', speed && speed > 0 ? 1000 / speed : null);
          } else if (input.channel === 'WATCH' && input.arrivedAtMs === input.measuredAtMs) {
            put(series.heart, seconds, 'supplied', input.value ? input.value.heartRateBpm : null);
          }
        }
        dirty = true;
      } else if (body.type === 'engine.changed') {
        put(series.pace, seconds, 'computed', body.payload.currentPaceSecPerKm);
        put(series.heart, seconds, 'computed', body.payload.heartRateBpm);
        dirty = true;
      }
    },
    replayed() { redraw(); },
  });
})();
