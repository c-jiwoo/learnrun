// 어드민 화면의 날짜·숫자 표기. 시각은 모두 한국 시간으로 보인다(spec FR-017).
const dateTime = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
});

const date = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
});

export function formatDateTime(value: string | null | undefined): string {
  return value ? dateTime.format(new Date(value)) : "-";
}

export function formatDate(value: string | null | undefined): string {
  return value ? date.format(new Date(value)) : "-";
}

/** 미터를 km 소수 한 자리로. */
export function formatKm(meters: number): string {
  return `${(meters / 1000).toFixed(1)}km`;
}
