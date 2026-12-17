# OpsPulse — Plataforma de Observabilidad e Incidencias
![OpsPulse CI](https://github.com/Erikgmzc/opspulse/actions/workflows/ci.yml/badge.svg)

API REST construida con **Spring Boot 3 (Java 21)** para la ingesta de eventos de integración, detección y seguimiento de incidencias, auditoría y observabilidad completa con **Prometheus**, **Grafana aprovisionado como código**, un **simulador en Python** y pipeline de **CI/CD con GitHub Actions y Trivy**.

> Proyecto orientado a backend, soporte técnico e ingeniería DevSecOps: demuestra aislamiento de puertos de métricas, trazabilidad de peticiones (`X-Trace-Id`), autenticación JWT con RBAC, migraciones Flyway, *dashboard-as-code* y validación automatizada.

---

## Arquitectura

```mermaid
flowchart LR
    SIM["Simulador Python\n(rol AGENT · no-root)"] -->|"POST /api/v1/events\nJWT Bearer"| API["OpsPulse API\nSpring Boot 3.4 · Java 21\n:8080 (público)"]
    API -->|"JPA + Flyway\nSQL / auditoría"| DB[("PostgreSQL 16\n127.0.0.1:5432")]
    API -.->|"Puerto interno aislado\n:9091/actuator/prometheus"| PROM["Prometheus v3.17.0\n127.0.0.1:9090\n4 reglas de alerta"]
    PROM -->|"Data source\n(access: proxy)"| GRAF["Grafana\n127.0.0.1:3000\nDashboard como código"]
    DEV["Navegador / QA"] -->|"Swagger UI\n:8080/swagger-ui.html"| API
    DEV -->|"Visualización"| GRAF
```

### Servicios del stack

| Servicio | Imagen / Runtime | Acceso local | Función |
| :--- | :--- | :--- | :--- |
| `api` | Spring Boot `3.4.3` (Java `21`) | `http://127.0.0.1:8080` | API REST, seguridad JWT/RBAC, OpenAPI y métricas Micrometer (`:9091` interno). |
| `postgres` | `postgres:16-alpine` | `127.0.0.1:5432` | Persistencia de servicios, eventos, incidencias, usuarios y auditoría. |
| `simulator` | Python (dependencias fijadas) | Sin puerto expuesto | Generador de tráfico sintético (`mixed`, `normal`, `error_spike`, `high_latency`) para `BOOKING_SYNC`, `PAYMENT_GW` y `NOTIFY_EMAIL`. |
| `prometheus` | `prom/prometheus:v3.17.0` | `http://127.0.0.1:9090` | Recolección cada `5 s` desde `api:9091` y evaluación de 4 reglas de alerta. |
| `grafana` | `grafana/grafana` (tag fijado en Compose) | `http://127.0.0.1:3000` | Visualización en tiempo real con data source y dashboard de 6 paneles aprovisionados por archivo. |

---

## Decisiones técnicas destacadas

* **Aislamiento del puerto de Actuator (`9091`):** el puerto público `8080` atiende tráfico de negocio y documentación OpenAPI, mientras que `/actuator/health`, `/actuator/info` y `/actuator/prometheus` se sirven en `management.server.port: 9091`, accesible únicamente dentro de la red interna de Docker (`opspulse_internal`). Así se evita exponer métricas o detalles operativos en el puerto público.
* **Métricas desacopladas del scrape:** `opspulse_incidents_active` se actualiza mediante `IncidentMetricsTracker` con `@Scheduled(fixedDelay = 5_000)` y una única consulta `GROUP BY` por servicio y severidad, almacenada en memoria con `AtomicLong`. Esto evita golpear PostgreSQL en cada petición de Prometheus y mantiene en `0` las combinaciones sin incidencias para que las series bajen limpiamente al resolverse.
* **Observabilidad como código:** tanto el data source (`infra/grafana/provisioning/datasources/prometheus.yml`) como el dashboard (`infra/grafana/dashboards/opspulse-overview.json`) se montan en solo lectura con `allowUiUpdates: false` y `disableDeletion: true`. Cualquier cambio pasa por Git.
* **Trazabilidad y seguridad:** filtro `TraceIdFilter` que propaga `X-Trace-Id` en cabeceras HTTP y logs estructurados (`[traceId=%X{traceId:-none}]`), autenticación stateless JWT con roles (`ADMIN`, `AGENT`, `VIEWER`), usuario administrador inicial configurable por variables de entorno, usuario no-root en el contenedor del simulador y control de OpenAPI mediante `OPENAPI_ENABLED`.
* **CI/CD y DevSecOps:** el workflow de GitHub Actions valida tests Java/Python, sintaxis JSON de Grafana, `docker compose config`, reglas con `promtool` y escaneo de seguridad con Trivy (bloqueando secretos filtrados y auditando vulnerabilidades/misconfiguración).

---

## Arranque rápido en local

### Requisitos
* Docker Desktop (o Docker Engine con Docker Compose v2).
* No es necesario instalar Java, Maven ni Python en el host para levantar el stack ni para ejecutar los tests.

### 1. Clonar y configurar variables de entorno

En **PowerShell (Windows)**:
```powershell
git clone https://github.com/Erikgmzc/opspulse.git
cd opspulse
Copy-Item .env.example .env
```

En **Bash (Linux / macOS)**:
```bash
git clone [https://github.com/Erikgmzc/opspulse.git
cd opspulse
cp .env.example .env
```

Edita `.env` y rellena como mínimo las contraseñas y secretos (no subas este archivo al repositorio):
* `POSTGRES_PASSWORD`
* `JWT_SECRET` (mínimo 32 caracteres aleatorios)
* `BOOTSTRAP_ADMIN_PASSWORD` (y opcionalmente `BOOTSTRAP_ADMIN_USERNAME` / `BOOTSTRAP_ADMIN_EMAIL`)
* `SIM_PASSWORD`
* `GRAFANA_ADMIN_PASSWORD`

### 2. Levantar el stack

```bash
docker compose up -d --build
docker compose ps
```

Asegúrate de haber cargado los servicios base de desarrollo (`db/seed_dev.sql` si aplica) y creado el usuario del simulador (`SIM_USERNAME`, rol `AGENT`, con `SIM_PASSWORD`) usando la cuenta administradora para que `opspulse-simulator` comience a ingestar eventos.

### 3. Accesos principales

| Recurso | URL |
| :--- | :--- |
| **Swagger UI (OpenAPI 3)** | `http://127.0.0.1:8080/swagger-ui.html` |
| **Esquema OpenAPI JSON** | `http://127.0.0.1:8080/v3/api-docs` |
| **Prometheus — Targets** | `http://127.0.0.1:9090/targets` |
| **Prometheus — Alertas** | `http://127.0.0.1:9090/alerts` |
| **Grafana — Dashboard** | `http://127.0.0.1:3000/d/opspulse-overview` |

Para probar endpoints protegidos en **Swagger UI**: ejecuta `POST /api/v1/auth/login`, copia el valor de `accessToken` (sin el prefijo `Bearer `), pulsa **Authorize** y pégalo.

---

## Métricas y alertas

### Métricas propias expuestas (Micrometer → Prometheus)

| Métrica | Tipo | Etiquetas | Uso |
| :--- | :--- | :--- | :--- |
| `opspulse_events_total` | Counter | `service`, `event_type`, `outcome` | Volumen de eventos y tasa de error por servicio. |
| `opspulse_integration_latency_seconds` | Timer (histograma) | `service` | Latencia reportada por cada integración externa (permite P95). |
| `opspulse_incidents_opened_total` | Counter | `service`, `severity` | Incidencias abiertas automáticamente al superar el umbral. |
| `opspulse_incidents_status_changes_total` | Counter | `service`, `from`, `to` | Cambios manuales de estado en el ciclo de vida. |
| `opspulse_incidents_active` | Gauge | `service`, `severity` | Foto de incidencias no resueltas (`status <> RESOLVED`). |

### Reglas de alerta (`infra/prometheus/rules.yml`)

| Alerta | Condición | `for` | Severidad |
| :--- | :--- | :--- | :--- |
| `OpsPulseApiDown` | `up{job="opspulse-api"} == 0` | `15s` | `critical` |
| `OpsPulseHighErrorRate` | Tasa de fallos (5 min) `> 20%` por servicio | `30s` | `warning` |
| `OpsPulseHighIntegrationLatencyP95` | Latencia P95 (5 min) `> 4000 ms` por servicio | `1m` | `warning` |
| `OpsPulseCriticalIncidentActive` | `opspulse_incidents_active{severity="CRITICAL"} > 0` | `10s` | `critical` |

### Paneles del dashboard `OpsPulse - Overview`

1. **Incidencias activas ahora mismo** (`stat` global con umbrales de color).
2. **Eventos por segundo y servicio** (`timeseries`, ventana `1m`).
3. **Tasa de error (%) — últimos 5 min** (`timeseries` con umbral visual en `20%`).
4. **Latencia P95 de integraciones (5 min)** (`timeseries` en `ms`).
5. **Incidencias activas por servicio** (`bargauge`).
6. **Incidencias activas por severidad** (`bargauge`).

### Simular un pico de fallos

Para ver reaccionar las gráficas y pasar las alertas de `inactive` → `pending` → `firing`:

1. Cambia temporalmente `SIM_MODE=error_spike` en `.env`.
2. Recrea solo el simulador: `docker compose up -d simulator`.
3. Observa `http://127.0.0.1:3000/d/opspulse-overview` y `http://127.0.0.1:9090/alerts` durante ~1 minuto.
4. Vuelve a `SIM_MODE=mixed` y ejecuta de nuevo `docker compose up -d simulator`.

---

## Tests y pipeline CI/CD

### Ejecución local con Docker (PowerShell)

```powershell
# Tests unitarios de la API (JUnit 5 + Mockito + SimpleMeterRegistry)
docker run --rm `
  -v "${PWD}/api:/workspace" `
  -v opspulse_m2_cache:/root/.m2 `
  -w /workspace `
  maven:3.9-eclipse-temurin-21 `
  mvn -B test

# Tests unitarios del simulador Python (unittest estándar)
docker run --rm `
  -v "${PWD}/simulator:/app:ro" `
  -w /app `
  opspulse-simulator `
  python -m unittest discover -s . -p "test_*.py" -v

# Validación de reglas de Prometheus
docker compose exec prometheus promtool check config /etc/prometheus/prometheus.yml
docker compose exec prometheus promtool check rules /etc/prometheus/rules.yml
```

### GitHub Actions (`.github/workflows/ci.yml`)

En cada `push` o `pull_request` sobre `main` se ejecutan cuatro jobs:
1. **`api-verify`:** compilación, tests y empaquetado Maven en Java 21 (Temurin).
2. **`simulator-test`:** verificación de sintaxis (`py_compile`) y tests unitarios en Python `3.12`.
3. **`infra-validate`:** parseo de `opspulse-overview.json`, `docker compose config --quiet` con `.env` ficticio temporal y validación con `promtool`.
4. **`security-scan`:** escaneo Trivy de secretos (`exit-code: 1` bloqueante), auditoría de dependencias/misconfiguración e inspección de imágenes Docker recién construidas (modo informe).

---

## Estructura del repositorio

```text
opspulse/
├── .github/workflows/ci.yml        # Pipeline CI/CD y escaneo Trivy
├── api/                            # Spring Boot 3.4.3 (Java 21)
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/opspulse/api/
│       │   ├── config/             # SecurityConfig, OpenApiConfig, TraceIdFilter, BootstrapAdminRunner
│       │   ├── controller/         # AuthController, OpsPulseController
│       │   ├── dto/                # AuthDtos, OpsDtos
│       │   ├── exception/          # GlobalExceptionHandler, ResourceNotFoundException
│       │   ├── model/              # Entidades JPA y enums
│       │   ├── repository/         # Repositorios Spring Data y vistas de reporting
│       │   └── service/            # AuthService, OpsPulseService, IncidentMetricsTracker
│       ├── main/resources/
│       │   ├── application.yml
│       │   └── db/migration/V1__init_schema.sql
│       └── test/java/com/opspulse/api/service/IncidentMetricsTrackerTest.java
├── db/seed_dev.sql                 # Datos semilla para desarrollo
├── infra/
│   ├── grafana/
│   │   ├── dashboards/opspulse-overview.json
│   │   └── provisioning/
│   │       ├── dashboards/dashboards.yml
│   │       └── datasources/prometheus.yml
│   └── prometheus/
│       ├── prometheus.yml
│       └── rules.yml
├── simulator/                      # Generador de tráfico Python
│   ├── Dockerfile
│   ├── requirements.txt
│   ├── simulator.py
│   └── test_simulator.py
├── .env.example
└── docker-compose.yml
```

---

## Evidencias visuales

Puedes añadir capturas propias en `docs/images/` (sin credenciales ni tokens JWT visibles) y descomentar estas referencias:


![Dashboard OpsPulse en Grafana](docs/images/grafana-overview.png)
![Alertas activas en Prometheus](docs/images/prometheus-alerts.png)
![Swagger UI](docs/images/swagger-ui.png)


---


## Seguridad y alcance

> **Entorno local / portfolio:** la configuración por defecto está pensada para ejecución local (`127.0.0.1`, HTTP interno y `OPENAPI_ENABLED=true`). Para un despliegue expuesto en internet se recomienda añadir TLS mediante reverse proxy, rotación de secretos, *rate limiting* en `/api/v1/auth/login`, `OPENAPI_ENABLED=false` y acceso restringido a Prometheus y Grafana.

### Medidas aplicadas
- Contenedores `api` y `simulator` ejecutándose como usuario no-root.
- Puertos publicados únicamente en loopback (`127.0.0.1`); puerto de gestión Actuator (`9091`) no publicado hacia el exterior.
- Autenticación stateless JWT (`HS256`, clave Base64 de al menos 256 bits) y contraseñas con `BCrypt`.
- Validación estricta de `X-Trace-Id` en `TraceIdFilter` para prevenir *log injection* y limpieza de `MDC` en bloque `finally`.
- Escaneo continuo en GitHub Actions con Trivy (bloqueo por secretos filtrados y auditoría de dependencias e imágenes).

### Triaje de vulnerabilidades conocidas (Trivy)
Tras actualizar a **Spring Boot `3.5.14`** y aplicar *overrides* de seguridad (`tomcat` `10.1.59`, `jackson` `2.21.7`, `spring-framework` `6.2.19`, `spring-data-bom` `2025.0.12`, `micrometer` `1.15.12`, `postgresql` `42.7.12`), se redujeron los hallazgos Java de 47 (`11 CRITICAL`, `36 HIGH`) a **2 `CRITICAL` y 0 `HIGH`**, y las dependencias Python del simulador quedaron limpias (`0`).

| Componente | CVE | Estado y motivo de aceptación temporal |
| :--- | :--- | :--- |
| `spring-webmvc:6.2.19` | `CVE-2026-47884` | Corregida en `7.0.9` (Spring Boot 4.x). Afecta a `XsltView`; no se usa en esta API REST JSON. |
| `spring-webmvc:6.2.19` | `CVE-2026-47890` | Corregida en `7.0.9` (Spring Boot 4.x). Afecta a SSE con vistas; no se usa en OpsPulse. |
| `debian 13.8` (`simulator`) | 11 `HIGH` (glibc, openssl, zstd, shadow-utils) | Contenedor interno sin puertos expuestos y sin uso de QUIC/HTTP/3 ni comprimidos no confiables. Parches sujetos a sincronización de imagen base / repositorio Debian. |

La migración a Spring Boot `4.x` queda planificada en una rama independiente.

## Próximas mejoras previstas

* Añadir Alertmanager para enrutar alertas por webhook/email/Slack.
* Incorporar tests de integración con Testcontainers (PostgreSQL real + seguridad RBAC `403`).
* Desplegar el stack en un entorno remoto con HTTPS (reverse proxy) y `OPENAPI_ENABLED=false` opcional.