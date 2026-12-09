# reembolsos

Servicio reactivo de reembolsos de salud (Cóndor Salud, prueba DS-BE-20261118-17w5). Decide cada solicitud con las condiciones de la póliza (vigencia, plazo de 90 días, deducible por año póliza, porcentaje y tope anual), guarda los acumulados por año póliza con bloqueo de fila y garantiza idempotencia persistente con `Idempotency-Key`.

Diseño: `docs/DISENO.md` · Plan: `docs/PLAN.md` · Decisiones: `DECISIONES.md`.

## Estado

| Parte | Estado |
|---|---|
| 1. Servicio, modelo de datos, semilla, 3 endpoints, seguridad, pruebas unitarias | Implementada |
| 2. Envío al SPT (outbox), simulador, cifrado, prueba de contrato | Pendiente (el reembolso aprobado ya deja su fila en `pago_pendiente`) |
| 3. INCIDENTE, RIESGOS, GUIA-EXTENSION, prueba de carga | Pendiente |

## Levantar todo con un solo comando (solo se necesita Docker)

```bash
docker compose up -d --build
```

Construye la imagen de la aplicación (`Dockerfile`, compila dentro del contenedor: no hace falta JDK), levanta PostgreSQL 17 y arranca la API cuando la BD está sana. Flyway crea el esquema (V1) y carga la semilla (V2).

- API: `http://localhost:8080`
- Token: `Authorization: Bearer token-local-de-desarrollo` (valor solo local; se cambia con `APP_TOKEN_SERVICIO` en `.env`)
- Postgres: `localhost:5433`
- Ver logs: `docker compose logs -f reembolsos`
- Volver a la semilla limpia: `docker compose down -v` y de nuevo `docker compose up -d --build`


## Requisitos para desarrollar

- JDK 17 (el wrapper de Gradle 9.9.3 descarga el resto).
- Docker.

## Pruebas (un solo comando, sin base de datos)

```bash
./gradlew test
# Windows con otro JDK en el sistema:
JAVA_HOME="/c/Program Files/Java/jdk-17" ./gradlew test
```

76 pruebas: reglas de negocio con los casos de la semilla (incluida la regresión del incidente INC-8830), idempotencia, factura duplicada, orden de bloqueo, controllers, errores HTTP y seguridad. Reporte: `build/reports/tests/test/index.html`.

## Ejecutar localmente sin Docker para la app (desarrollo)

```bash
cp .env.example .env                 # valores solo de desarrollo
docker compose up -d postgres        # Postgres en localhost:5433

export DB_CLAVE=reembolsos_local
export APP_TOKEN_SERVICIO=token-local-de-desarrollo
./gradlew bootRun                    # Flyway crea el esquema (V1) y carga la semilla (V2)
```

La aplicación no arranca si faltan `DB_CLAVE` o `APP_TOKEN_SERVICIO` (no tienen valor por defecto).

| Variable | Uso | Por defecto |
|---|---|---|
| `APP_TOKEN_SERVICIO` | token de servicio que envía la app (`Authorization: Bearer`) | obligatorio |
| `DB_CLAVE` | clave de Postgres (R2DBC y Flyway) | obligatorio |
| `DB_USUARIO` | usuario de Postgres | `reembolsos` |
| `DB_R2DBC_URL` / `DB_JDBC_URL` | URL de la BD | `localhost:5433/reembolsos` |
| `SERVER_PORT` | puerto HTTP | `8080` |

Detener: `docker compose down -v` (borra los datos).

## Endpoints

Todos exigen `Authorization: Bearer $APP_TOKEN_SERVICIO`; sin token o con un token incorrecto responden 401, y cualquier ruta no declarada se niega.

| Método y ruta | Respuestas |
|---|---|
| `POST /reembolsos` (encabezado `Idempotency-Key`: UUID) | 201 (`APROBADO` o `RECHAZADO`), 400, 401, 404 asegurado, 409 factura ya aprobada, 422 clave reutilizada con otra solicitud |
| `GET /reembolsos/{id}` | 200 (sin diagnóstico), 401, 404 |
| `GET /asegurados/{aseguradoId}/acumulados?fecha=AAAA-MM-DD` | 200, 400 (fecha mal formada o fuera de vigencia), 401, 404 |

Cada `POST` exitoso escribe datos reales (reembolso, acumulados y, si el valor es mayor que 0, una fila en `pago_pendiente`).

```bash
TOKEN=token-local-de-desarrollo

# Aprobado: ASE-03 (POL-101 familiar, deducible de la póliza ya consumido en 350.000) → 50.000 / 120.000
cat > solicitud.json <<'EOF'
{"aseguradoId":"ASE-03","fechaAtencion":"2026-11-10","tipoGasto":"CONSULTA","numeroFactura":"FE-90001",
 "nitEmisor":"900123456","valorFactura":200000,"diagnosticoCie10":"J069"}
EOF
curl -i -X POST http://localhost:8080/reembolsos \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -H "Idempotency-Key: 6f0c1a52-3d0e-4b7a-9a43-6b1f1d2c9e01" --data @solicitud.json

# Reintento con la misma clave → 201 con el mismo id; misma clave con otro valor → 422

# Rechazado: ASE-05 está RETIRADO → 201 RECHAZADO / ASEGURADO_NO_ACTIVO (cambiar aseguradoId y la clave)

curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/reembolsos/RB-0001
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/asegurados/ASE-04/acumulados?fecha=2026-03-20"
```

Con fechas reales: la fecha de solicitud es la de hoy en Bogotá, por eso `fechaAtencion` debe estar dentro de los últimos 90 días y dentro de la vigencia de la póliza (POL-103 venció el 2026-04-30 y POL-900 vence el 2026-12-31).

## Arquitectura

Hexagonal con la estructura fija de `CLAUDE.md`: `domain` (modelos, gateways, casos de uso; sin Spring), `infraestructure/entry_points/reactive_web` (controllers, seguridad, errores) e `infraestructure/driven_adapters/reactive_repository/*_r2dbc` (SQL). `application` solo registra los beans.

| Principio o patrón | Dónde | Para qué |
|---|---|---|
| Responsabilidad única | `ReembolsoController` (HTTP), `ReembolsoUseCase` (reglas), `AcumuladoAdapter` (SQL de bloqueo), `GlobalExceptionHandler` (errores → HTTP) | cada clase cambia por una sola razón |
| Inversión de dependencias | los casos de uso dependen de gateways (`AcumuladoGateway`, `TransaccionGateway`…), no de R2DBC | reglas probadas sin BD |
| Segregación de interfaces | `ReembolsoGateway`, `AcumuladoGateway`, `PagoPendienteGateway`, `TransaccionGateway` separados | cada caso de uso ve solo lo que usa |
| Value Object | `AnioPoliza`, `ClaveDeducible` | el año póliza y el ámbito del deducible se deciden en un solo lugar |
| Unit of Work | `TransaccionGateway.enTransaccion` | reembolso, acumulados y fila del outbox: todo o nada |
| Idempotent Receiver | `clave_idempotencia` única + huella SHA-256 | reintentos de la app, en cualquier instancia |
| Bloqueo pesimista | `INSERT … ON CONFLICT DO NOTHING` + `SELECT … FOR UPDATE`, siempre deducible → tope | sin doble consumo de deducible ni interbloqueos |
| Adapter, Repository, DTO, Mapper, Builder | adapters R2DBC, `ReembolsoRepository`, DTOs, MapStruct, Lombok | separar contrato, dominio y persistencia |
