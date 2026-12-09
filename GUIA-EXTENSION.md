# Guía: agregar `POST /reembolsos/{id}/reconsideracion`

Objetivo: que un asegurado pida revisar un reembolso **rechazado**. El endpoint solo **radica** la solicitud; la decisión la toma un analista después (fuera de alcance). No recalcula ni toca acumulados.

Lee antes `CLAUDE.md` (estructura y convenciones). Sigue el mismo camino que `POST /reembolsos`: copia su forma, no la inventes.

## 1. Contrato

```
POST /reembolsos/{id}/reconsideracion
Authorization: Bearer <token de servicio>
Idempotency-Key: <UUID>
{ "justificacion": "texto de 10 a 500 caracteres" }
```

| Respuesta | Cuándo |
|---|---|
| 201 `{ id, reembolsoId, estado: "RADICADA", fechaRadicacion }` | Radicada (o reintento con la misma clave y el mismo cuerpo: mismo cuerpo de respuesta). |
| 400 | Falta la clave o la justificación, o su largo es inválido. |
| 401 | Sin token válido. |
| 404 | El reembolso no existe. |
| 409 | El reembolso no está `RECHAZADO`, o ya tiene una reconsideración. |
| 422 | Misma `Idempotency-Key` con otra justificación. |

Reglas: solo reembolsos `RECHAZADO`; **una** reconsideración por reembolso; la justificación puede tener datos de salud → **no loguearla** (`@ToString.Exclude`).

## 2. Pasos (en este orden)

1. **Migración** `src/main/resources/db/migration/V<siguiente número libre>__reconsideracion.sql`. Nunca edites V1/V2 ya aplicadas.
   ```sql
   CREATE TABLE reconsideracion (
     id                 VARCHAR(20) PRIMARY KEY,           -- RC-0001
     reembolso_id       VARCHAR(20) NOT NULL REFERENCES reembolso(id),
     justificacion      VARCHAR(500) NOT NULL,
     estado             VARCHAR(20)  NOT NULL,             -- RADICADA
     clave_idempotencia UUID         NOT NULL,
     huella             CHAR(64)     NOT NULL,
     fecha_radicacion   TIMESTAMPTZ  NOT NULL
   );
   CREATE UNIQUE INDEX ux_reconsideracion_reembolso ON reconsideracion(reembolso_id);       -- una por reembolso
   CREATE UNIQUE INDEX ux_reconsideracion_clave     ON reconsideracion(clave_idempotencia);
   CREATE SEQUENCE reconsideracion_seq;
   ```
2. **Dominio** en `domain/model/reconsideracion/`: `Reconsideracion` (Lombok, sin anotaciones de Spring), `EstadoReconsideracion { RADICADA }` y `gateway/ReconsideracionGateway` con solo `siguienteId()`, `registrar(...)`, `consultarPorClave(UUID)`.
3. **Caso de uso** `domain/usecase/reconsideracion/ReconsideracionUseCase.radicar(reembolsoId, justificacion, clave)`:
   1. Valida obligatorios y largo → `CampoObligatorioException` / `CampoInvalidoException` (400).
   2. Consulta el reembolso con `ReembolsoGateway.consultarReembolso` → si no existe, `RecursoNoEncontradoException` (404).
   3. Busca la clave: si existe con la misma huella, devuélvela; con otra huella → `ClaveIdempotenciaReutilizadaException` (422). Usa el mismo SHA-256 que `ReembolsoUseCase`.
   4. Si el reembolso no está `RECHAZADO` → `RecursoDuplicadoException` o una excepción de conflicto (409).
   5. Inserta. Si el adapter devuelve `RestriccionUnicaException`: relee por clave (reintento concurrente → idempotente); si no existe, ya hay otra reconsideración → 409.
   Todo reactivo: nada de `block()`, `subscribe()` ni `Thread.sleep`.
4. **Adapter** en `infraestructure/driven_adapters/reactive_repository/reconsideracion_r2dbc/`: entidad, repositorio, transformer y adapter. Usa **INSERT** (no `save`) y traduce SQLSTATE 23505 a `RestriccionUnicaException` como `ReembolsoAdapter.esViolacionUnica` (D-39).
5. **Bean** en `application/UsecaseConfig` (inyecta `Clock`, nunca `LocalDate.now()` directo).
6. **Entrada** en `infraestructure/entry_points/reactive_web/reembolso/`: método `@PostMapping("/{id}/reconsideracion")` en `ReembolsoController` (o un controller propio), `ReconsideracionSolicitudDTO`, `ReconsideracionDTO` y su transformer MapStruct. `@ResponseStatus(CREATED)`.
7. **Seguridad**: en `SecurityConfig` agrega `.pathMatchers(HttpMethod.POST, "/reembolsos/*/reconsideracion").authenticated()`. Si no lo haces, la regla "denegar lo no declarado" responderá 401/403.
8. **Errores**: no hace falta tocar `GlobalExceptionHandler` si reutilizas las excepciones existentes.

## 3. Pruebas mínimas (`./gradlew test` debe seguir en verde)

- `ReconsideracionUseCaseTest` (Mockito + StepVerifier): rechazado → RADICADA; aprobado → 409; inexistente → 404; misma clave y cuerpo → mismo id; misma clave y otro cuerpo → 422; segunda reconsideración → 409; carrera (23505 y la clave existe) → idempotente. Usa los rechazados de la semilla de ENUNCIADO §4.1 (p. ej. RB-0004).
- `ReembolsoControllerTest`: 201, 400 y 401 sin token.
- Manual contra Postgres: `docker compose up -d postgres`, `bootRun`, curl del README cambiando la ruta.

## 4. No hagas

- No cambies el estado del reembolso ni los acumulados desde este endpoint.
- No loguees la justificación ni el cuerpo.
- No guardes la idempotencia en memoria (fue la causa de INC-8834).
- Registra tus supuestos en `DECISIONES.md` con el siguiente D-xx.
