// 015 대시보드 shell(T049, web-protocol 1·2·6절).
// - 앱 화면의 토큰으로 POST /session을 열고 받은 세션 키는 이 탭 메모리에만 둔다(localStorage·URL에 넣지 않는다).
// - WS 첫 메시지로 auth를 보낸다. 앱은 snapshot → 누적 로그 1..S → replay.complete(S) → 증분 순서로 보낸다.
// - (simulationId, sequence)로 중복을 버린다. snapshot을 화면 상태의 기준으로 쓰고 과거 로그로 현재 상태를 되돌리지 않는다.
// - 끊기면 잠시 뒤 다시 붙어 전체 누적 로그를 다시 받는다. 응답을 못 받은 명령은 다시 보내지 않는다.
// - 조작 명령(T065)은 requestId를 붙여 보내기만 한다. 결과는 command.result로 온다.
// - 계약 1.1.0(T094): 연결 명령(scripts/simulator_connect.py)이 연 주소의 #token= 으로 바로 세션을 열고 주소에서 지운다.
//   fragment는 서버로 가는 요청에 실리지 않는다. 실행 시작·중단(execution.*)은 sendExecution으로 보낸다.
'use strict';

const Sim = (() => {
  const PROTOCOL = '1.1.0';
  const panels = [];
  let sessionKey = null;
  let socket = null;
  let retryMs = 1000;
  let simulationId = null;
  const seen = new Set();
  const events = [];
  let snapshot = null;
  let replaying = false;

  const $ = (id) => document.getElementById(id);

  function setConnection(text, cls) {
    const el = $('connection');
    el.textContent = text;
    el.className = 'pill ' + (cls || '');
  }

  function register(panel) {
    panels.push(panel);
  }

  function each(method, ...args) {
    for (const panel of panels) {
      if (typeof panel[method] === 'function') {
        try { panel[method](...args); } catch (e) { console.error(method, e); }
      }
    }
  }

  async function openSession(token) {
    const response = await fetch('/session', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ token }),
    });
    if (!response.ok) throw new Error(response.status === 401 ? '토큰이 맞지 않는다' : '세션을 열지 못했다(' + response.status + ')');
    return (await response.json()).sessionKey;
  }

  function connect() {
    if (!sessionKey) return;
    socket = new WebSocket('ws://' + location.host + '/ws');
    setConnection('연결 중', '');
    socket.onopen = () => {
      socket.send(JSON.stringify({ protocolVersion: PROTOCOL, type: 'auth', simulationId: null, payload: { sessionKey } }));
      retryMs = 1000;
    };
    socket.onmessage = (message) => {
      let body;
      try { body = JSON.parse(message.data); } catch (_) { return; }
      handle(body);
    };
    socket.onclose = (event) => {
      setConnection('끊김', 'off');
      socket = null;
      each('disconnected');
      // 다른 세션이 열려 닫혔으면(정책 위반) 다시 붙지 않고 토큰을 다시 받는다.
      if (event.code === 1008) {
        sessionKey = null;
        showLogin('다른 브라우저 세션이 열려 연결을 닫았다. 토큰을 다시 입력한다.');
        return;
      }
      setTimeout(connect, retryMs);
      retryMs = Math.min(retryMs * 2, 10000);
    };
  }

  function handle(body) {
    if (body.protocolVersion !== PROTOCOL) return;
    switch (body.type) {
      case 'snapshot':
        // 구독마다 snapshot 뒤에 누적 로그 1..S를 처음부터 다시 받는다. 화면을 비우고 다시 쌓는다.
        // 다른 실행으로 바뀌었어도 자동으로 잇지 않고 새 실행 기준으로 그린다.
        simulationId = body.simulationId;
        seen.clear();
        events.length = 0;
        each('reset');
        snapshot = body.payload;
        replaying = true;
        setConnection('복원 중', '');
        each('snapshot', snapshot);
        break;
      case 'replay.complete':
        replaying = false;
        setConnection('연결됨', 'on');
        each('replayed', events);
        break;
      default:
        if (typeof body.sequence !== 'number') {
          each('message', body);
          return;
        }
        if (body.simulationId !== simulationId) return;
        if (seen.has(body.sequence)) return;
        seen.add(body.sequence);
        events.push(body);
        each('event', body, { replaying });
    }
  }

  function showLogin(error) {
    $('login').hidden = false;
    $('dashboard').hidden = true;
    const el = $('login-error');
    el.hidden = !error;
    el.textContent = error || '';
  }

  async function login(token) {
    try {
      sessionKey = await openSession(token);
      $('login').hidden = true;
      $('dashboard').hidden = false;
      each('shown');
      connect();
    } catch (error) {
      showLogin(error.message);
    }
  }

  function start() {
    $('login-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const input = $('token');
      const token = input.value.trim();
      input.value = '';
      await login(token);
    });
    // 연결 명령이 넘긴 토큰. 성공·실패와 관계없이 주소에서 먼저 지운다.
    const match = /^#token=([A-Za-z0-9_-]+)$/.exec(location.hash);
    if (location.hash) history.replaceState(null, '', location.pathname + location.search);
    if (match) login(match[1]);
  }

  /** 조작 명령을 보낸다. 연결이 없으면 보내지 않고 null이다. 끊겨도 다시 보내지 않는다. */
  function send(type, payload) {
    if (!socket || socket.readyState !== WebSocket.OPEN || !simulationId) return null;
    const requestId = crypto.randomUUID();
    socket.send(JSON.stringify({ protocolVersion: PROTOCOL, type, simulationId, requestId, payload }));
    return requestId;
  }

  /** 코스 명령. 실행과 무관해 simulationId는 null이다. 응답은 스트림에 쌓이지 않고 message로 온다. */
  function sendCourse(type, payload) {
    if (!socket || socket.readyState !== WebSocket.OPEN) return null;
    const requestId = crypto.randomUUID();
    socket.send(JSON.stringify({ protocolVersion: PROTOCOL, type, simulationId: null, requestId, payload }));
    return requestId;
  }

  /**
   * 실행 시작·중단(execution.start·stop). 시작은 실행이 없어도 보내므로 simulationId 없이 보낸다.
   * 응답은 스트림에 쌓이지 않고 message로 온다. 연결이 없으면 null이다.
   */
  function sendExecution(type, payload) {
    if (!socket || socket.readyState !== WebSocket.OPEN) return null;
    const requestId = crypto.randomUUID();
    socket.send(JSON.stringify({ protocolVersion: PROTOCOL, type, simulationId: type === 'execution.stop' ? simulationId : null, requestId, payload }));
    return requestId;
  }

  /** 세션 키로 조회 API를 부른다. 키는 header로만 보낸다. */
  async function fetchJson(path) {
    if (!sessionKey) throw new Error('세션이 없다');
    const response = await fetch(path, { headers: { Authorization: 'Bearer ' + sessionKey } });
    const body = await response.json().catch(() => null);
    if (!response.ok) throw new Error(body && body.error ? body.error.message : '요청 실패(' + response.status + ')');
    return body;
  }

  /** 조작 이력을 합친 시나리오와 결과를 받아 파일로 저장한다. 세션 키는 header로만 보낸다. */
  async function exportExecution() {
    if (!sessionKey || !simulationId) throw new Error('실행이 없다');
    const response = await fetch('/executions/' + encodeURIComponent(simulationId) + '/export', {
      headers: { Authorization: 'Bearer ' + sessionKey },
    });
    if (!response.ok) {
      const body = await response.json().catch(() => null);
      throw new Error(body && body.error ? body.error.message : '내보내지 못했다(' + response.status + ')');
    }
    const url = URL.createObjectURL(await response.blob());
    const link = document.createElement('a');
    link.href = url;
    link.download = 'simulation-' + simulationId + '.json';
    link.click();
    URL.revokeObjectURL(url);
  }

  /** 가상 경과 ms를 h:mm:ss로. */
  function formatTime(ms) {
    const total = Math.floor(ms / 1000);
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = total % 60;
    return (h > 0 ? h + ':' + String(m).padStart(2, '0') : String(m)) + ':' + String(s).padStart(2, '0');
  }

  document.addEventListener('DOMContentLoaded', start);

  return {
    register,
    send,
    sendCourse,
    sendExecution,
    fetchJson,
    exportExecution,
    formatTime,
    get snapshot() { return snapshot; },
    get events() { return events; },
  };
})();
