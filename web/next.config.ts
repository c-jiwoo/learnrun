import type { NextConfig } from "next";

// 016 어드민: tailscale serve 뒤에서 Host가 127.0.0.1:3100으로 올 수 있어 브라우저 Origin(tailnet 호스트)을 Server Action 허용 목록에 넣는다.
// 값은 빌드 때 읽는다. host만 적는다(예: k15e104.tail27f35d.ts.net). research R3
const adminAllowedOrigin = process.env.ADMIN_ALLOWED_ORIGIN;

const nextConfig: NextConfig = {
  cacheComponents: true,
  partialPrefetching: true,
  // tailnet 어드민 이미지(web/Dockerfile)가 .next/standalone만 담는다.
  output: "standalone",
  experimental: {
    serverActions: {
      allowedOrigins: adminAllowedOrigin ? [adminAllowedOrigin] : [],
    },
  },
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
