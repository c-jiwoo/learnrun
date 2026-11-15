# 런런 웹

런런의 웹 사이트다. Next.js App Router, TypeScript, Tailwind CSS v4, pnpm을 쓴다. 지금은 랜딩(`/`)만 있고, 다른 페이지는 담당자가 아래 절차대로 추가한다.

## 실행

Node 20.9 이상과 pnpm이 필요하다(`corepack enable`로 켤 수 있다).

```bash
cd web
pnpm install
cp .env.example .env.local   # 로컬 서버 주소. 서버를 안 붙이면 생략해도 된다
pnpm dev                     # http://localhost:3000
```

| 명령                                | 용도                                |
| ----------------------------------- | ----------------------------------- |
| `pnpm dev`                          | 개발 서버                           |
| `pnpm build`                        | 프로덕션 빌드                       |
| `pnpm lint`                         | ESLint                              |
| `pnpm typecheck`                    | 라우트 타입 생성 뒤 `tsc`           |
| `pnpm format` / `pnpm format:check` | Prettier(Tailwind 클래스 정렬 포함) |

MR 전에는 `pnpm lint`, `pnpm typecheck`, `pnpm format:check`, `pnpm build`를 모두 통과시킨다. Jenkins도 `web/`이 바뀐 MR·dev push에서 `pnpm install --frozen-lockfile` 뒤 같은 네 명령을 돌린다(`Jenkinsfile`의 `Web` 단계). 배포는 하지 않는다.

## 폴더 구조

```
web/
├─ app/                 라우트만 둔다. page.tsx는 features를 불러오기만 한다
│  ├─ layout.tsx        루트 레이아웃(글꼴, 메타데이터)
│  ├─ globals.css       Tailwind와 디자인 토큰(@theme)
│  ├─ not-found.tsx
│  └─ page.tsx          /  랜딩
├─ features/            페이지별 작업 폴더
│  └─ landing/
│     ├─ index.ts       밖으로 내보내는 것만 적는다
│     ├─ landing-page.tsx
│     └─ components/    이 페이지에서만 쓰는 컴포넌트
├─ components/ui/       여러 페이지가 같이 쓰는 공용 UI(Button, ButtonLink, Card, Container)
└─ lib/                 API 호출(api.ts), className 유틸(cn.ts)
```

- 페이지 담당은 자기 `features/<페이지>` 폴더 안에서 작업한다. 다른 페이지의 `features` 폴더를 직접 import하지 않는다.
- 두 페이지 이상에서 쓰게 된 컴포넌트는 `components/ui`로 올린다. 공용 UI를 바꾸면 쓰는 페이지 담당에게 알린다.
- 파일 이름은 kebab-case(`hero-section.tsx`), 컴포넌트 이름은 PascalCase(`HeroSection`)로 쓴다.

## 새 페이지 추가하기

`/download`를 예로 든다.

1. `features/download/`를 만들고 화면 컴포넌트와 `index.ts`를 둔다.

   ```tsx
   // features/download/download-page.tsx
   export function DownloadPage() {
     return <main className="flex-1">...</main>;
   }
   ```

2. `app/download/page.tsx`에서 불러오기만 한다. 페이지 제목은 여기서 `metadata`로 정한다(`%s | 런런` 형식으로 붙는다).

   ```tsx
   import type { Metadata } from "next";
   import { DownloadPage } from "@/features/download";

   export const metadata: Metadata = { title: "다운로드" };

   export default function Page() {
     return <DownloadPage />;
   }
   ```

3. 여러 페이지가 헤더·사이드바 같은 레이아웃을 같이 쓰면 route group으로 묶고 그 안에 `layout.tsx`를 둔다. 괄호 폴더는 URL에 들어가지 않는다.

   ```
   app/(site)/layout.tsx          공개 페이지 헤더·푸터
   app/(site)/download/page.tsx   /download
   app/(console)/layout.tsx       내부 페이지 사이드바
   app/(console)/admin/page.tsx   /admin
   ```

   랜딩을 그룹으로 옮길 때는 `app/page.tsx`를 `app/(site)/page.tsx`로 옮긴다. 같은 URL을 두 곳에 두면 빌드가 실패한다.

- 랜딩의 다운로드 버튼은 Jenkins dev 빌드가 올리는 최신 APK(`https://learn-run.run/download/latest/learnrun-app.apk`)로 바로 연결한다. 다운로드 페이지를 따로 만들면 `features/landing/components/hero-section.tsx`의 링크를 그 페이지로 바꾼다.
- 어드민·로깅처럼 사용자 데이터나 서버 로그를 보는 페이지는 화면 틀까지만 만든다. 권한·열람 기록·보여 줄 범위는 016 spec에서 정하고, 인증이 붙기 전에는 배포하지 않는다.

## 스타일 규칙

- 디자인 원본은 레포 루트 `DESIGN.md`다. 토큰은 `app/globals.css`의 `@theme`에 옮겨 두었다.
- 페이지 코드에는 hex 색, `text-[13px]`·`p-[18px]` 같은 임의 값, Tailwind 기본 색(`bg-zinc-50` 등)을 쓰지 않는다. 아래 토큰 유틸리티만 쓴다.
- 필요한 값이 없으면 `DESIGN.md`에 먼저 추가하고 `globals.css`에 옮긴 뒤 쓴다.

| 종류   | 예시                                                                                                                                           |
| ------ | ---------------------------------------------------------------------------------------------------------------------------------------------- |
| 색     | `bg-screen`, `bg-surface`, `text-text-secondary`, `text-primary-text`, `from-primary-start to-primary-end`                                     |
| 글꼴   | `font-sans`(Noto Sans KR, 기본), `font-display`(Jua, 제목), `font-number`(Manrope, 숫자)                                                       |
| 글자   | `text-display`, `text-headline`, `text-title`, `text-body`, `text-body-small`, `text-label`, `text-caption`, `text-micro`, `text-number-large` |
| 간격   | `p-card`, `px-screen`, `gap-xxs`~`gap-xxl`, `py-xxl`                                                                                           |
| 반경   | `rounded-card`, `rounded-key`, `rounded-badge` 등                                                                                              |
| 그림자 | `shadow-card`, `shadow-key`, `shadow-primary`                                                                                                  |

- 숫자를 보여 줄 때는 `font-number tabular-nums`로 폭을 고정한다.
- 다크 모드는 디자인 전이라 넣지 않는다.

## API 호출

`lib/api.ts`의 `apiFetch`로 서버 `/api/v1`을 부른다.

```ts
const profile = await apiFetch<Profile>("/me/profile");
```

- `NEXT_PUBLIC_API_BASE_URL`을 비우면 같은 도메인의 `/api/v1`을 부른다. 배포 환경에서는 nginx가 `/api/`를 서버로 넘긴다.
- 실패하면 `ApiError`(`status`, `body`)를 던진다.

## 배포

공개 웹은 아직 배포하지 않는다. Jenkins는 검사만 하고 이미지를 만들지 않는다.

어드민 콘솔(`/admin`)은 `Dockerfile`로 이미지를 만들어 EC2에서 `infra/admin-web/compose.yaml`로 띄우고 `tailscale serve`로 tailnet에만 연다. 절차는 `infra/README.md`의 "어드민 웹(016)"에 있다. 자동 배포는 없어서 `web/`을 고친 뒤에는 EC2에서 직접 다시 빌드한다.
