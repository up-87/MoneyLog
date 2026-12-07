FROM node:24-slim
WORKDIR /app
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml .npmrc ./
RUN --mount=type=secret,id=loglib-token,required=true \
    trap 'rm -f /tmp/loglib.npmrc' EXIT; \
    printf '//npm.pkg.github.com/:_authToken=%s\n' "$(tr -d '\r' < /run/secrets/loglib-token)" > /tmp/loglib.npmrc; \
    NPM_CONFIG_USERCONFIG=/tmp/loglib.npmrc corepack pnpm install --frozen-lockfile
COPY . .
EXPOSE 5175
CMD ["corepack", "pnpm", "run", "dev", "--", "--host"]
