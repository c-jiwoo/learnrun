# 016 tailnet 어드민 웹 이미지(infra/admin-web). Next standalone 출력만 담는다.
# NEXT_PUBLIC_*와 Server Action 허용 origin은 빌드 때 들어가므로 build arg로 받는다(research R3).
FROM node:22-bookworm-slim AS build
WORKDIR /app
RUN corepack enable
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
RUN pnpm install --frozen-lockfile
COPY . .
ARG ADMIN_ALLOWED_ORIGIN
ARG NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID
ENV ADMIN_ALLOWED_ORIGIN=${ADMIN_ALLOWED_ORIGIN} \
    NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID=${NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID} \
    NEXT_TELEMETRY_DISABLED=1
RUN pnpm build

FROM node:22-bookworm-slim
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0
RUN useradd --system --uid 10001 learnrun
COPY --from=build --chown=learnrun /app/.next/standalone ./
COPY --from=build --chown=learnrun /app/.next/static ./.next/static
USER learnrun
EXPOSE 3000
CMD ["node", "server.js"]
