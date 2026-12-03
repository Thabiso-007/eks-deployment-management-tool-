# EKS DevOps Portal — frontend

Angular 21 single-page app (standalone components, signals, zoneless change detection) for the
EKS deployment management portal. Red & white engineering-console theme.

```bash
npm install
npm start        # http://localhost:4200, proxies /api → http://127.0.0.1:8090
npm run build    # production bundle in dist/frontend/browser
```

The dev proxy (`proxy.conf.json`) targets the preview harness in `../mock-api`. Point it at the
Spring Boot backend (`http://127.0.0.1:8080`) when running the real API — the harness exists only so
the UI can be opened without Java, AWS or PostgreSQL.

Pages: overview · services · service detail (images/rollback, ALB ingress & TLS, Helm values, delivery) ·
ingress & certificates · repositories · delivery board · environments.

See the [root README](../README.md) for the full architecture and API contract.
