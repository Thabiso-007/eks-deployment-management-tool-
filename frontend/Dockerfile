# Deployment image only — local development runs `npm start` against the API.
# CI (.github/workflows/portal-ci.yml) builds and pushes this image to GHCR.

# ---------- build ----------
FROM node:22-alpine AS build
WORKDIR /workspace
COPY package*.json ./
RUN npm ci
COPY . .
RUN npx ng build --configuration production

# ---------- runtime ----------
FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf.template
COPY --from=build /workspace/dist/frontend/browser /usr/share/nginx/html

ENV BACKEND_URL=http://eks-devops-portal-backend:8080
EXPOSE 8080
CMD ["sh", "-c", "envsubst '$$BACKEND_URL' < /etc/nginx/conf.d/default.conf.template > /etc/nginx/conf.d/default.conf && exec nginx -g 'daemon off;'"]
