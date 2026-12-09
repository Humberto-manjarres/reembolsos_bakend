# Diseño — servicio de reembolsos (Partes 1 y 2)

Documento de diseño para `webflux-developer`. Las decisiones numeradas (D-xx) y los supuestos (S-xx) están en `DECISIONES.md`; el plan por fases en `docs/PLAN.md`. Clasificación de hallazgos: **Confirmado** (evidencia en archivo), **Probable**, **Hipótesis**, **Sin resolver**.

## 0. Contexto analizado

| Hallazgo | Clasificación | Evidencia |
|---|---|---|
| Proyecto nuevo de Spring Initializr: solo `ReembolsosApplication` y `contextLoads` | Confirmado | `src/main/java/co/condorsal/reembolsos/ReembolsosApplication.java`, `src/test/.../ReembolsosApplicationTests.java:6` |
| Spring Boot 4.2.0, Java 17 toolchain, Gradle 9.9.3 | Confirmado | `build.gradle:3,12`, `gradle/wrapper/gradle-wrapper.properties:3` |
| Ya están R2DBC, Flyway, `flyway-database-postgresql`, `spring-jdbc`, driver JDBC y R2DBC de Postgres, Security, WebFlux, Lombok y los starters de prueba de Boot 4 | Confirmado | `build.gradle:21-37` |
| Falta MapStruct, `reactor-test` explícito, JaCoCo, Testcontainers | Confirmado (ausentes en `build.gradle`) | `build.gradle:20-38` |
| `reactor-test` llega transitivamente con `spring-boot-starter-webflux-test` | Sin resolver | `./gradlew dependencies --configuration testRuntimeClasspath` y buscar `reactor-test` |
| Configuración en `application.properties` (el skill exige `application.yml`) | Confirmado | `src/main/resources/application.properties:1` |
| `contextLoads` fallará sin Postgres | Probable | arranca R2DBC + Flyway contra `localhost` |
| No es repositorio Git | Confirmado | entorno de la sesión |
| JDK instalado y versión real del wrapper en ejecución | Sin resolver | `ls "/c/Program Files/Java/"`, `./gradlew --version` |
| Spring Boot detecta beans `JavaMigration` y los pasa a Flyway | Probable | `FlywayAutoConfiguration` recibe `ObjectProvider<JavaMigration>`; verificar al arrancar (log de Flyway con V3) |
| `@Scheduled` admite métodos que devuelven `Mono` (Spring se suscribe; `fixedDelay` se mide al completar) | Probable | Spring Framework 6.1+; verificar con una prueba de arranque o log |
| Jackson 3 (Boot 4) respeta `spring.jackson.deserialization.accept-float-as-int=false` | Probable | verificar con prueba de controller (`valorFactura: 1500.5` → 400) |
| Testcontainers 2.x renombró los módulos (`testcontainers-postgresql`) | Probable | `./gradlew dependencyInsight --dependency testcontainers` |

## 1. Modelo de datos

### 1.1 Entidades de API (las 3 del enunciado)

**Póliza** (solo lectura, semilla)

| Campo | Tipo Java / SQL | Obligatorio | Único | Origen |
|---|---|---|---|---|
| id | `String` / `VARCHAR(20)` | sí | PK | semilla |
| tipo | `TipoPoliza` / `VARCHAR(10)` CHECK | sí | — | semilla |
| tomador | `String` / `VARCHAR(120)` | sí | — | semilla |
| inicioVigencia, finVigencia | `LocalDate` / `DATE` | sí | — | semilla |
| porcentajeReembolso | `int` / `SMALLINT` 0..100 | sí | — | semilla |
| deducibleAnual | `long` / `BIGINT` | sí | — | semilla |
| topeAnualAsegurado | `long` / `BIGINT` | sí | — | semilla |

**Asegurado** (solo lectura, semilla)

| Campo | Tipo | Obligatorio | Sensible | Notas |
|---|---|---|---|---|
| id | `VARCHAR(20)` PK | sí | — | |
| poliza_id | FK | sí | — | |
| tipo_documento | `VARCHAR(5)` | sí | — | |
| numero_documento | `TEXT` | sí | **sí, cifrado** | solo lo usa el envío al SPT |
| nombre | `VARCHAR(120)` | sí | dato personal (no se loguea) | |
| parentesco | `VARCHAR(15)` | sí | — | |
| estado | `ACTIVO`/`RETIRADO` | sí | — | |
| banco, tipo_cuenta | `VARCHAR` | sí | — | |
| numero_cuenta | `TEXT` | sí | **sí, cifrado** | solo lo usa el envío al SPT |

**Reembolso**

| Campo | Tipo | Obligatorio en POST | Origen | Notas |
|---|---|---|---|---|
| id | `VARCHAR(20)` PK | — | servidor: `RB-%04d` con `reembolso_seq` (empieza en 9) | |
| aseguradoId | `VARCHAR(20)` FK | sí | cliente | 404 si no existe |
| fechaAtencion | `DATE` | sí, ISO, no futura | cliente | |
| fechaSolicitud | `DATE` | — | servidor (hoy en Bogotá) | |
| tipoGasto | enum | sí | cliente | valor inválido → 400 |
| numeroFactura | `VARCHAR(30)` | sí | cliente | |
| nitEmisor | `VARCHAR(20)` | sí | cliente | NULL solo en semilla (no viene en la muestra) |
| valorFactura | `long` / `BIGINT` > 0 | sí, entero | cliente | decimal → 400 |
| diagnosticoCie10 | `TEXT` cifrado | sí, patrón `^[A-Z][0-9]{2}[0-9A-Z]{0,4}$` | cliente | no se devuelve ni se envía al SPT |
| anioPolizaDesde | `DATE` | — | servidor | año póliza cargado; NULL si rechazado |
| valorDeducible, valorReembolsado | `BIGINT` | — | servidor | |
| estado, motivoRechazo | enum | — | servidor | |
| estadoPago, ordenPago | enum, `VARCHAR(40)` | — | servidor / outbox | |
| claveIdempotencia | `UUID` único | encabezado obligatorio | cliente | |
| hashSolicitud | `CHAR(64)` | — | servidor | SHA-256 hex |
| creadoEn | `TIMESTAMPTZ` | — | servidor | |

### 1.2 Tablas técnicas (no son entidades de API)

- `acumulado_deducible`: deducible consumido por **ámbito** (`POLIZA` o `ASEGURADO`) y año póliza.
- `acumulado_asegurado`: valor reembolsado por asegurado y año póliza (tope).
- `pago_pendiente`: outbox de órdenes de pago al SPT.
- `control_envio_spt`: una fila; cupo global de llamadas al SPT por segundo.

### 1.3 Relaciones

- `asegurado.poliza_id → poliza.id` (N:1). `reembolso.asegurado_id → asegurado.id` (N:1). `pago_pendiente.reembolso_id → reembolso.id` (1:0..1).
- Referencias por clave de negocio (los ids del enunciado ya son claves de negocio).

## 2. Esquema SQL (Flyway)

Ubicación: `src/main/resources/db/migration/`. Con `spring.flyway.group=true` las migraciones pendientes corren en una sola transacción (la semilla en claro de V2 nunca queda confirmada sin cifrar por V3).

### 2.1 `V1__esquema.sql` (propuesto)

```sql
CREATE TABLE poliza (
    id                    VARCHAR(20)  PRIMARY KEY,
    tipo                  VARCHAR(10)  NOT NULL CHECK (tipo IN ('FAMILIAR', 'COLECTIVA')),
    tomador               VARCHAR(120) NOT NULL,
    inicio_vigencia       DATE         NOT NULL,
    fin_vigencia          DATE         NOT NULL,
    porcentaje_reembolso  SMALLINT     NOT NULL CHECK (porcentaje_reembolso BETWEEN 0 AND 100),
    deducible_anual       BIGINT       NOT NULL CHECK (deducible_anual >= 0),
    tope_anual_asegurado  BIGINT       NOT NULL CHECK (tope_anual_asegurado > 0),
    CONSTRAINT ck_poliza_vigencia CHECK (fin_vigencia >= inicio_vigencia)
);

CREATE TABLE asegurado (
    id                VARCHAR(20)  PRIMARY KEY,
    poliza_id         VARCHAR(20)  NOT NULL REFERENCES poliza (id),
    tipo_documento    VARCHAR(5)   NOT NULL,
    numero_documento  TEXT         NOT NULL,             -- cifrado: v1:<base64>
    nombre            VARCHAR(120) NOT NULL,
    parentesco        VARCHAR(15)  NOT NULL,
    estado            VARCHAR(10)  NOT NULL CHECK (estado IN ('ACTIVO', 'RETIRADO')),
    banco             VARCHAR(10)  NOT NULL,
    tipo_cuenta       VARCHAR(10)  NOT NULL CHECK (tipo_cuenta IN ('AHORROS', 'CORRIENTE')),
    numero_cuenta     TEXT         NOT NULL              -- cifrado: v1:<base64>
);

CREATE SEQUENCE reembolso_seq START WITH 9;

CREATE TABLE reembolso (
    id                  VARCHAR(20) PRIMARY KEY,
    asegurado_id        VARCHAR(20) NOT NULL REFERENCES asegurado (id),
    fecha_atencion      DATE        NOT NULL,
    fecha_solicitud     DATE        NOT NULL,
    tipo_gasto          VARCHAR(15) NOT NULL CHECK (tipo_gasto IN ('CONSULTA', 'EXAMEN', 'MEDICAMENTO', 'HOSPITALIZACION')),
    numero_factura      VARCHAR(30) NOT NULL,
    nit_emisor          VARCHAR(20),                      -- NULL solo en filas históricas de la semilla
    valor_factura       BIGINT      NOT NULL CHECK (valor_factura > 0),
    diagnostico_cie10   TEXT,                             -- cifrado; NULL solo en la semilla
    anio_poliza_desde   DATE,                             -- NULL si fue rechazado
    valor_deducible     BIGINT      NOT NULL CHECK (valor_deducible >= 0),
    valor_reembolsado   BIGINT      NOT NULL CHECK (valor_reembolsado >= 0),
    estado              VARCHAR(10) NOT NULL CHECK (estado IN ('APROBADO', 'RECHAZADO')),
    motivo_rechazo      VARCHAR(30) CHECK (motivo_rechazo IN ('ASEGURADO_NO_ACTIVO', 'FUERA_DE_VIGENCIA', 'FUERA_DE_PLAZO')),
    estado_pago         VARCHAR(10) NOT NULL CHECK (estado_pago IN ('NO_APLICA', 'PENDIENTE', 'ENVIADA')),
    orden_pago          VARCHAR(40),
    clave_idempotencia  UUID,                             -- NULL solo en la semilla
    hash_solicitud      CHAR(64),
    creado_en           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_reembolso_motivo  CHECK ((estado = 'RECHAZADO') = (motivo_rechazo IS NOT NULL)),
    CONSTRAINT ck_reembolso_valores CHECK (valor_deducible + valor_reembolsado <= valor_factura)
);

-- Idempotencia persistente: dos solicitudes con la misma clave nunca crean dos reembolsos,
-- aunque lleguen a instancias distintas o una instancia se reinicie.
CREATE UNIQUE INDEX ux_reembolso_clave_idempotencia ON reembolso (clave_idempotencia);

-- Una factura no se aprueba dos veces aunque la app genere otra Idempotency-Key (doble envío).
-- Parcial: un rechazo no bloquea un envío posterior válido. NULLs de la semilla no chocan.
CREATE UNIQUE INDEX ux_reembolso_factura_aprobada ON reembolso (nit_emisor, numero_factura)
    WHERE estado = 'APROBADO';

CREATE TABLE acumulado_deducible (
    ambito               VARCHAR(10) NOT NULL CHECK (ambito IN ('POLIZA', 'ASEGURADO')),
    ambito_id            VARCHAR(20) NOT NULL,            -- poliza.id o asegurado.id según el ámbito
    anio_poliza_desde    DATE        NOT NULL,
    deducible_consumido  BIGINT      NOT NULL DEFAULT 0 CHECK (deducible_consumido >= 0),
    actualizado_en       TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (ambito, ambito_id, anio_poliza_desde)
);

CREATE TABLE acumulado_asegurado (
    asegurado_id       VARCHAR(20) NOT NULL REFERENCES asegurado (id),
    anio_poliza_desde  DATE        NOT NULL,
    reembolsado        BIGINT      NOT NULL DEFAULT 0 CHECK (reembolsado >= 0),
    actualizado_en     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (asegurado_id, anio_poliza_desde)
);

CREATE TABLE pago_pendiente (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reembolso_id        VARCHAR(20) NOT NULL UNIQUE REFERENCES reembolso (id),
    asegurado_id        VARCHAR(20) NOT NULL REFERENCES asegurado (id),
    referencia_cliente  VARCHAR(20) NOT NULL UNIQUE CHECK (referencia_cliente ~ '^[A-Za-z0-9]{1,20}$'),
    valor               BIGINT      NOT NULL CHECK (valor > 0),
    concepto            VARCHAR(40) NOT NULL,
    estado              VARCHAR(10) NOT NULL CHECK (estado IN ('PENDIENTE', 'VERIFICAR', 'ENVIADA', 'FALLIDA')),
    intentos            INT         NOT NULL DEFAULT 0,
    proximo_intento_en  TIMESTAMPTZ NOT NULL DEFAULT now(),   -- también es el "lease" del reclamo
    orden_id            VARCHAR(40),
    ultimo_error        VARCHAR(200),                          -- sin datos sensibles
    creado_en           TIMESTAMPTZ NOT NULL DEFAULT now(),
    actualizado_en      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- El poller solo recorre lo que falta enviar; las filas ENVIADA/FALLIDA (la mayoría) no entran al índice.
CREATE INDEX ix_pago_pendiente_por_enviar ON pago_pendiente (proximo_intento_en)
    WHERE estado IN ('PENDIENTE', 'VERIFICAR');

CREATE TABLE control_envio_spt (
    id             SMALLINT    PRIMARY KEY CHECK (id = 1),
    ventana_desde  TIMESTAMPTZ NOT NULL
);
INSERT INTO control_envio_spt (id, ventana_desde) VALUES (1, '-infinity');
```

### 2.2 Índices justificados

| Índice | Consulta que sirve | Por qué |
|---|---|---|
| PK `poliza.id`, `asegurado.id` | lectura del asegurado con su póliza (JOIN por PK) | 1 lectura por solicitud, O(log n) sobre 1.150.000 filas |
| PK `reembolso.id` | `GET /reembolsos/{id}` | |
| `ux_reembolso_clave_idempotencia` | búsqueda por `Idempotency-Key` + garantía de unicidad entre instancias | reemplaza la caché en memoria de 2.9.0 |
| `ux_reembolso_factura_aprobada` (parcial) | impedir doble aprobación de la misma factura | INC-8834 |
| PK compuesta de `acumulado_deducible` / `acumulado_asegurado` | lectura y bloqueo de la fila del año póliza | la decisión nunca recorre `reembolso` |
| `ix_pago_pendiente_por_enviar` (parcial) | reclamo del poller | pequeño aunque la tabla crezca |
| **No** se crean índices por `asegurado_id`, `poliza`, `fecha_solicitud` en `reembolso` | ninguna consulta del servicio filtra por ellos | cada índice extra encarece el INSERT del pico (7.000 filas/día, 200 rpm); los reportes no son de este servicio |

### 2.3 `V2__datos_semilla.sql` (propuesto)

- Inserta las 4 pólizas, los 8 asegurados (documento y cuenta **en claro**, los cifra V3 en la misma transacción) y los 8 reembolsos tal como están en §4.1 del enunciado.
- Reembolsos de la semilla: `nit_emisor`, `diagnostico_cie10`, `clave_idempotencia`, `hash_solicitud` = NULL; `anio_poliza_desde` calculado; `estado_pago` = `ENVIADA` (con `orden_pago` NULL) para los aprobados con valor > 0 (RB-0001, RB-0005, RB-0007) y `NO_APLICA` para el resto. **No** se insertan filas en `pago_pendiente` (S-04: ya los pagó el legacy; evita pagar de nuevo historia).
- Acumulados = suma exacta de las filas aprobadas de la muestra (S-05):

| Tabla | Clave | Valor |
|---|---|---|
| acumulado_deducible | (POLIZA, POL-101, 2025-08-01) | 120000 (RB-0001) |
| acumulado_deducible | (POLIZA, POL-101, 2026-08-01) | 350000 (RB-0002 + RB-0003) |
| acumulado_deducible | (POLIZA, POL-102, 2025-02-15) | 150000 (RB-0006) |
| acumulado_deducible | (POLIZA, POL-102, 2026-02-15) | 600000 (RB-0005) |
| acumulado_deducible | (ASEGURADO, ASE-07, 2026-01-01) | 250000 (RB-0007) |
| acumulado_deducible | (ASEGURADO, ASE-08, 2026-01-01) | 180000 (RB-0008) |
| acumulado_asegurado | (ASE-01, 2025-08-01) | 160000 |
| acumulado_asegurado | (ASE-04, 2026-02-15) | 11900000 |
| acumulado_asegurado | (ASE-07, 2026-01-01) | 135000 |

Las filas con 0 no se siembran: se crean al primer uso (§3.3).

### 2.4 `V3__CifrarDatosSemilla` (migración Java)

`infraestructure/driven_adapters/reactive_repository/cifrado/V3__CifrarDatosSemilla.java` extiende `BaseJavaMigration`, es bean de Spring (recibe `CifradorAesGcm`) y recorre por JDBC `asegurado` cifrando `numero_documento` y `numero_cuenta` cuyo valor no empiece por `v1:`. Es idempotente y corre en la misma transacción que V2 (`spring.flyway.group=true`). Bloqueante solo durante el arranque (Flyway es JDBC por naturaleza).

## 3. Acumulados por año póliza

### 3.1 Año póliza

Value Object `AnioPoliza(desde, hasta)` en `domain/model/poliza`, calculado por `Poliza.anioPolizaDe(fecha)`:

```
n     = ChronoUnit.YEARS.between(inicioVigencia, fecha)      // años completos
desde = inicioVigencia.plusYears(n)
hasta = min(desde.plusYears(1).minusDays(1), finVigencia)
```

Ejemplos (pruebas): POL-101 y 2026-07-31 → 2025-08-01..2026-07-31; POL-101 y 2026-08-01 → 2026-08-01..2027-07-31; POL-102 y 2026-03-03 → 2026-02-15..2027-02-14; POL-900 → 2026-01-01..2026-12-31. `Poliza.cubre(fecha)` = `inicio ≤ fecha ≤ fin`. Inicio 29-feb: `plusYears` da 28-feb (documentado, no probado).

### 3.2 Ámbito del deducible

```
ámbito = poliza.tipo == FAMILIAR ? (POLIZA, poliza.id) : (ASEGURADO, asegurado.id)
```

Vive en **un solo lugar**: el método estático `ClaveDeducible.de(poliza, aseguradoId)` del modelo `acumulado` (record `ClaveDeducible(ambito, ambitoId)`), usado por `ReembolsoUseCase` (al decidir) y `AcumuladoUseCase` (al consultar) para que nunca diverjan. Si la regla cambia (p. ej. en la sustentación), se cambia ese método y su prueba, sin migrar esquema. El tope usa siempre `acumulado_asegurado`.

Efecto colateral deseado: en colectivas el bloqueo es por asegurado (3.800 empleados de POL-C-0412 no compiten entre sí); en familiares es por póliza (≤ 7 asegurados compiten, volumen mínimo).

### 3.3 Creación de la fila y bloqueo (decisión D-07, D-08)

Elección: **`SELECT … FOR UPDATE` dentro de una transacción reactiva** (`TransactionalOperator` sobre `R2dbcTransactionManager`), precedido de **`INSERT … ON CONFLICT DO NOTHING`**.

Por qué no el `UPDATE` condicional atómico: el cálculo necesita *dos* valores bloqueados (deducible y tope) y depende de uno para el otro (`min` encadenados, truncamiento). Un `UPDATE … RETURNING` por tabla obliga a escribir la regla de negocio en SQL y a devolver el "valor aplicado" (Postgres < 18 no tiene `OLD` en `RETURNING`). Con `FOR UPDATE` la regla queda en Java, en el caso de uso, probada con unitarias; el SQL solo bloquea, lee y escribe. Ambos enfoques serializan igual a nivel de fila.

Secuencia dentro de la transacción (adapter `AcumuladoAdapter` con `DatabaseClient`):

```sql
-- 1) asegurar que la fila exista (no falla si otra transacción la creó o la está creando)
INSERT INTO acumulado_deducible (ambito, ambito_id, anio_poliza_desde)
VALUES (:ambito, :ambitoId, :desde) ON CONFLICT DO NOTHING;

-- 2) bloquear y leer el último valor confirmado
SELECT deducible_consumido FROM acumulado_deducible
 WHERE ambito = :ambito AND ambito_id = :ambitoId AND anio_poliza_desde = :desde
   FOR UPDATE;

-- 3) y 4) lo mismo para el tope, SIEMPRE después del deducible (orden fijo = sin interbloqueos)
INSERT INTO acumulado_asegurado (asegurado_id, anio_poliza_desde) VALUES (:aseg, :desde) ON CONFLICT DO NOTHING;
SELECT reembolsado FROM acumulado_asegurado WHERE asegurado_id = :aseg AND anio_poliza_desde = :desde FOR UPDATE;

-- 5) el caso de uso calcula; el adapter escribe con guarda defensiva
UPDATE acumulado_deducible SET deducible_consumido = deducible_consumido + :aplicado, actualizado_en = now()
 WHERE ambito = :ambito AND ambito_id = :ambitoId AND anio_poliza_desde = :desde
   AND deducible_consumido + :aplicado <= :deducibleAnual;          -- 0 filas = error (no debería ocurrir)
UPDATE acumulado_asegurado SET reembolsado = reembolsado + :valor, actualizado_en = now()
 WHERE asegurado_id = :aseg AND anio_poliza_desde = :desde
   AND reembolsado + :valor <= :topeAnual;
```

Nivel de aislamiento: READ COMMITTED (por defecto). `SELECT … FOR UPDATE` en READ COMMITTED espera al bloqueo y devuelve la versión confirmada más reciente, que es justo lo que se necesita. SERIALIZABLE se descarta: obligaría a reintentar por fallos de serialización.

### 3.4 Flujo completo de `ReembolsoUseCase.crearReembolso(solicitud, clave)`

```
1. Obligatorios (todos juntos)                       → 400 CampoObligatorioException
2. Formato/rango (valor>0, fecha no futura, CIE-10)  → 400 CampoInvalidoException
3. huella = SHA-256(aseguradoId|fechaAtencion|tipoGasto|numeroFactura|nitEmisor|valorFactura)
4. reembolsoGateway.consultarPorClaveIdempotencia(clave)
      existe y huella igual    → devolver el existente (201, mismo cuerpo, estadoPago actual)
      existe y huella distinta → 422 ClaveIdempotenciaReutilizadaException
5. aseguradoGateway.consultarAsegurado(id) (con su póliza, sin datos sensibles) → vacío: 404
6. hoy = LocalDate.now(clock); reglas de rechazo (no activo → fuera de vigencia → fuera de plazo)
      rechazado → reembolsoGateway.registrarReembolso(RECHAZADO, NO_APLICA) sin transacción de acumulados
7. aprobado → transaccionGateway.enTransaccion(() ->
      id = reembolsoGateway.siguienteId()
      ded = acumuladoGateway.bloquearDeducible(ámbito, anio)      (INSERT ON CONFLICT + FOR UPDATE)
      top = acumuladoGateway.bloquearAcumuladoAsegurado(aseg, anio)
      calcular deducibleAplicado, valorReembolsado (reglas en el caso de uso)
      reembolsoGateway.registrarReembolso(APROBADO, estadoPago = valor>0 ? PENDIENTE : NO_APLICA)
      acumuladoGateway.sumarDeducible(...); acumuladoGateway.sumarReembolsado(...)
      si valor > 0: pagoPendienteGateway.registrarPagoPendiente(reembolsoId, referencia = id sin "-", valor, concepto)
   )
8. onErrorResume(RestriccionUnicaException) → releer por clave:
      existe → paso 4 (respuesta idempotente o 422)
      no existe → 409 RecursoDuplicadoException("Factura", nit + "/" + número)
```

Nota sobre el punto 8: el adapter traduce `DataIntegrityViolationException` a una excepción de dominio técnica neutra (`RestriccionUnicaException`, en `domain/model/exception`, sin HTTP propio) y el caso de uso decide qué significa. Así el dominio no importa Spring.

### 3.5 `AcumuladoUseCase.consultarAcumulados(aseguradoId, fecha)`

1. `fecha` opcional (por defecto hoy en Bogotá); formato inválido → 400. 2. Asegurado (con póliza) → 404. 3. `poliza.cubre(fecha)` falso → 400 `CampoInvalidoException("fecha", "fuera de la vigencia de la póliza")`. 4. Lectura **sin bloqueo** de las dos filas (ausente = 0). 5. `saldoTope = topeAnual − reembolsadoAnio`. Respuesta: `aseguradoId, anioPolizaDesde, anioPolizaHasta, deducibleAnual, deducibleConsumido (del ámbito), reembolsadoAnio, topeAnual, saldoTope`. El GET no crea filas.

## 4. Idempotencia persistente

| Aspecto | Diseño |
|---|---|
| Clave | encabezado `Idempotency-Key`, obligatorio, UUID; ausente o mal formado → 400 |
| Dónde | columnas `reembolso.clave_idempotencia` (UUID) y `reembolso.hash_solicitud`, en la **misma fila y la misma transacción** que el reembolso: no puede existir uno sin el otro |
| Restricción | `ux_reembolso_clave_idempotencia` (único) |
| Huella | SHA-256 hex de `aseguradoId|fechaAtencion|tipoGasto|numeroFactura|nitEmisor|valorFactura` (normalizados con `trim`). El diagnóstico se excluye: no influye en la decisión y es sensible (un hash sin sal de un CIE-10 se revierte por fuerza bruta) |
| Reintento, misma huella | 201 con el mismo `id`, `estado`, valores; `estadoPago` actual (puede haber pasado a `ENVIADA`) |
| Reintento, huella distinta | 422 `"La Idempotency-Key ya se usó con otra solicitud"` |
| Reintento concurrente (otra instancia, la original aún en curso) | la segunda espera en el bloqueo de fila (mismo asegurado) o en el índice único; al confirmar la primera recibe la violación única, hace *rollback* de todo lo suyo y relee → respuesta idempotente |
| Solicitudes que fallaron con 400/404 | no se guardan: el reintento vuelve a dar el mismo error (determinístico) |
| Expiración | ninguna (16 bytes por fila; la clave sirve de auditoría). Ver RIESGOS |

## 5. Outbox hacia el SPT

### 5.1 Por qué fuera de la solicitud

La app corta a los 3 s y el SPT tiene p99 de 7 s y horario restringido: una llamada síncrona haría fallar o duplicar solicitudes y rompería el p95 ≤ 600 ms. La fila `pago_pendiente` se inserta **en la misma transacción** que el reembolso y los acumulados: o se guardan los tres o ninguno.

### 5.2 Estados

```
PENDIENTE --POST 201 RECIBIDA------------------------------> ENVIADA (orden_id; reembolso.estado_pago=ENVIADA, orden_pago)
PENDIENTE --POST 409 (ordenId original)--------------------> ENVIADA
PENDIENTE --POST 400 (errores)-----------------------------> FALLIDA (log.error con nombres de campo, sin valores)
PENDIENTE --503 FUERA_DE_HORARIO---------------------------> PENDIENTE (próxima apertura; no cuenta intento)
PENDIENTE --timeout | 5xx | 503 otro | error de conexión---> VERIFICAR (backoff)
PENDIENTE/VERIFICAR --401/403------------------------------> mismo estado (backoff + log.error: problema de configuración)
VERIFICAR --GET con órdenes--------------------------------> ENVIADA (ordenId encontrado)
VERIFICAR --GET vacío--------------------------------------> PENDIENTE (proximo_intento_en = now)
VERIFICAR --GET falla--------------------------------------> VERIFICAR (backoff)
intentos >= maxIntentos (12)-------------------------------> FALLIDA (log.error; reproceso manual)
```

Regla clave: **tras un resultado ambiguo nunca se reenvía el POST sin consultar antes**. Dentro de 24 h el SPT devolvería 409 con el `ordenId`, pero después de 24 h (p. ej. intento ambiguo el sábado 19:59, siguiente ventana el lunes 06:00 = 34 h) pagaría dos veces. La consulta por `referenciaCliente` cubre 90 días.

`ENVIADA` actualiza `pago_pendiente` y `reembolso` en una transacción del adapter (`registrarEnvioConfirmado`).

### 5.3 Reparto entre instancias y límite de 5 rps

Cada instancia ejecuta `PagoScheduler` cada 1 s (`@Scheduled(fixedDelayString = "${spt.intervalo-envio:1s}")` sobre un método que devuelve `Mono<Void>`). En cada ciclo:

1. Si ahora (Bogotá) está fuera de lunes–sábado 06:00–20:00 → no hace nada.
2. **Cupo global** (una sola sentencia, atómica entre instancias):
   ```sql
   UPDATE control_envio_spt SET ventana_desde = now()
    WHERE id = 1 AND ventana_desde <= now() - interval '1 second'
   RETURNING ventana_desde;
   ```
   0 filas → otra instancia ya tiene el cupo de este segundo; termina.
3. **Reclamo** con `SKIP LOCKED` y *lease*:
   ```sql
   WITH candidatos AS (
       SELECT id FROM pago_pendiente
        WHERE estado IN ('PENDIENTE', 'VERIFICAR') AND proximo_intento_en <= now()
        ORDER BY proximo_intento_en
        LIMIT :cupo                              -- 5
          FOR UPDATE SKIP LOCKED)
   UPDATE pago_pendiente p
      SET proximo_intento_en = now() + :lease,   -- 60 s: nadie más lo toma mientras se envía
          actualizado_en = now()
     FROM candidatos c
    WHERE p.id = c.id
   RETURNING p.*;
   ```
   La transacción del reclamo dura milisegundos; el bloqueo no se mantiene durante la llamada HTTP. Si la instancia muere a mitad, el *lease* vence y otra la retoma (y el paso VERIFICAR / el 409 del SPT evitan el doble pago).
4. Cada fila reclamada = **una** llamada (POST si `PENDIENTE`, GET si `VERIFICAR`). Inicios espaciados 200 ms (el primero inmediato) para que en cualquier ventana de 1 s no haya más de 5 inicios, sin importar cuántas instancias haya (3 o 6 como en el incidente).
5. Datos de pago (`tipoDocumento`, `numeroDocumento`, `banco`, `tipoCuenta`, `numeroCuenta`) se leen y descifran en el momento del envío con `AseguradoGateway.consultarDatosPago` (no se copian al outbox).

Capacidad: 5 rps = 300 órdenes/min > 200 solicitudes/min del pico (y no todas generan pago).

### 5.4 Backoff

`proximo = now + min(30 s · 2^(intentos−1), 30 min) ± 20 % jitter`. `FUERA_DE_HORARIO` → próxima apertura (06:00 del siguiente día hábil) sin contar intento. Máximo 12 intentos (≈ 4 h de reintentos efectivos) → `FALLIDA`.

### 5.5 Idempotencia hacia el SPT

- `referenciaCliente` = id del reembolso sin guion (`RB-0009` → `RB0009`): determinística, alfanumérica, ≤ 20, única (`UNIQUE` en `pago_pendiente`).
- 409 del SPT = éxito con el `ordenId` original.
- Consulta GET antes de reenviar tras resultado ambiguo (ventana de 90 días > ventana de deduplicación de 24 h).
- `concepto` = `"Reembolso RB0009"` (sin diagnóstico ni nombre).

### 5.6 Adapter del SPT

`SptConsumerAdapter extends Consumer implements PagoConsumerGateway`: `WebClient` con `baseUrl = ${SPT_URL}`, encabezado `X-Api-Key` (`${SPT_API_KEY}`), timeout 10 s por llamada (p99 7 s), **sin reintentos dentro del adapter** (los reintentos los gobierna el outbox). Traduce estado HTTP a `ResultadoEnvio` (CREADA, DUPLICADA, RECHAZADA, FUERA_DE_HORARIO, AMBIGUO, NO_AUTORIZADO) sin lanzar excepciones al caso de uso. `SptOrdenPagoRequest` con `@ToString.Exclude` en documento y cuenta.

## 6. Cifrado y protección de datos sensibles

| Dato | Almacenamiento | Logs | Llamadas externas |
|---|---|---|---|
| `numero_documento` | AES-256-GCM | nunca | solo al SPT (lo necesita) |
| `numero_cuenta` | AES-256-GCM | nunca | solo al SPT (lo necesita) |
| `diagnostico_cie10` | AES-256-GCM | nunca | nunca (el SPT no lo necesita); no se devuelve en el GET |
| token de servicio, `X-Api-Key` | solo variable de entorno | nunca | — |

- **Algoritmo**: AES/GCM/NoPadding, clave de 256 bits en Base64 desde `CIFRADO_CLAVE_V1`; IV aleatorio de 12 bytes por valor (`SecureRandom`), tag de 128 bits; formato `v1:<base64(iv || cifrado || tag)>`. El prefijo de versión permite rotar (`CIFRADO_CLAVE_V2`, descifrar por prefijo, recifrar en segundo plano).
- **Dónde**: `CifradorAesGcm` (bean) en `driven_adapters/reactive_repository/cifrado`; lo usan `AseguradoAdapter` (descifra solo en `consultarDatosPago`) y `ReembolsoAdapter` (cifra el diagnóstico al insertar; nunca lo descifra). El dominio maneja texto claro; la persistencia nunca.
- **Blind index**: **no se necesita** — ninguna consulta filtra por documento, cuenta o diagnóstico (todo es por `aseguradoId`/`id`). Si en el futuro se busca por documento: columna `numero_documento_hmac = HMAC-SHA256(clave_indice, documento_normalizado)` con índice, clave distinta a la de cifrado.
- **Logs**: no se loguean cuerpos (se elimina la práctica de 2.9.0); `@ToString.Exclude` en campos sensibles de `Asegurado/DatosPago`, `Reembolso`, DTOs, entities y `SptOrdenPagoRequest`; mensajes de error con ids, nunca valores; `GlobalExceptionHandler` no reenvía el mensaje de `ServerWebInputException` (puede contener fragmentos del cuerpo); WebClient sin `wiretap`; `logging.level.reactor.netty=WARN`. Prueba con `CapturedOutput` que verifique que documento, cuenta y diagnóstico de una solicitud no aparecen en la salida.
- **Por qué no pgcrypto/TDE**: pgcrypto enviaría la clave a la BD en cada consulta (y a sus logs de sentencias); el cifrado de disco no protege frente a quien tiene acceso a la BD o a un respaldo.

## 7. Simulador del SPT

Subproyecto Gradle `spt-simulador` (`settings.gradle: include 'spt-simulador'`), Spring Boot WebFlux mínimo, paquete `co.condorsal.sptsimulador`, estado en memoria (`ConcurrentHashMap<referenciaCliente, List<Orden(ordenId, creadaEn, valor)>>`). No sigue la arquitectura hexagonal: es un doble de prueba (decisión D-26).

Contrato implementado: `POST /spt/v1/ordenes-pago` (validación completa → 400 con lista de errores; 409 con `ordenId` original dentro de la ventana; 201 `{ordenId, estado: "RECIBIDA"}`), `GET /spt/v1/ordenes-pago?referenciaCliente=X` (90 días), `X-Api-Key` obligatoria (401 si no coincide — supuesto S-15).

Comportamientos configurables por variables de entorno (y opcionalmente `PUT /spt/admin/config` en caliente, P2):

| Variable | Efecto | Defecto |
|---|---|---|
| `SIM_API_KEY` | llave esperada | (obligatoria) |
| `SIM_LATENCIA_P50_MS`, `SIM_LATENCIA_P99_MS` | 99 % de respuestas cerca del p50, 1 % con la latencia p99 | 300, 7000 |
| `SIM_PROB_503` | 503 **antes** de crear la orden | 0.0 |
| `SIM_PROB_503_TRAS_CREAR` | crea la orden y responde 503 (resultado ambiguo) | 0.0 |
| `SIM_PROB_LENTO_TRAS_CREAR` + `SIM_LENTO_MS` | crea la orden y tarda más que el timeout del cliente | 0.0, 15000 |
| `SIM_HORARIO_ACTIVO`, `SIM_HORA_APERTURA`, `SIM_HORA_CIERRE`, `SIM_ZONA` | 503 `FUERA_DE_HORARIO` fuera de lunes–sábado [apertura, cierre) | true, 06, 20, America/Bogota |
| `SIM_FORZAR_FUERA_DE_HORARIO` | siempre 503 `FUERA_DE_HORARIO` | false |
| `SIM_VENTANA_DEDUP` | ventana de deduplicación (acortable para probar la regla de 24 h) | PT24H |
| `SIM_MAX_RPS` | registra `WARN LIMITE_EXCEDIDO` (y responde 429) si recibe más de N llamadas en 1 s: evidencia de que el limitador funciona | 5 |

Se levanta en `docker-compose.yml` como servicio `spt-simulador` (puerto 8090) y la app apunta a `SPT_URL=http://spt-simulador:8090`. `GET /spt/admin/estadisticas` (P2) devuelve órdenes por referencia y máximo de llamadas por segundo observado (para verificar "sin duplicados" y "≤ 5 rps" en la demo).

## 8. Prueba de contrato

`SptConsumerAdapterContratoTest` (en `src/test/.../driven_adapters/reactive_web/pago/`): el `SptConsumerAdapter` real contra un `HttpServer` del JDK (patrón de `consumo-rest.md`, sin dependencias nuevas) que **valida la petición contra el contrato §4.2** y responde las variantes del contrato:

- Petición: método y ruta exactos, `Content-Type: application/json`, `X-Api-Key` presente, cuerpo con exactamente `referenciaCliente, tipoDocumento, numeroDocumento, bancoCodigo, tipoCuenta, numeroCuenta, valor, concepto`; `referenciaCliente` cumple `^[A-Za-z0-9]{1,20}$`; `valor` entero > 0; `concepto` ≤ 40; **ausencia** de `diagnosticoCie10`, `nombre`, `aseguradoId`.
- Respuestas: 201 → `CREADA` con `ordenId`; 409 → `DUPLICADA` con `ordenId` original; 400 → `RECHAZADA` con errores; 503 `FUERA_DE_HORARIO` → `FUERA_DE_HORARIO`; 503 otro y timeout → `AMBIGUO`; 401 → `NO_AUTORIZADO`; GET con lista vacía y con órdenes.

Alternativas descartadas: Pact / Spring Cloud Contract (dependencia y tiempo de configuración que no caben en 120 min; con un proveedor que no es nuestro no hay verificación del lado proveedor).

## 9. Cómo el diseño previene el incidente del 4 de noviembre (§4.1)

### 9.1 Qué pasó (evidencia de los logs)

| Hecho | Línea de log |
|---|---|
| 2.9.0 introdujo cuatro cambios: deducible unificado por póliza, retiro de `acumulado_asegurado` con cálculo en línea desde `reembolso`, log del cuerpo de la solicitud y (implícito) idempotencia en memoria | 21:30:02 `deploy … notas=…`; 08:03:10 `caché de idempotencia en memoria vacía` |
| `findReembolsosByPoliza` carga 412.318 filas por solicitud de POL-C-0412 (1,8–2,4 s) | 08:01:14, 08:02:52, 08:17:30 |
| Heap 81–95 %, pausas de GC de 2,9–4,1 s, OutOfMemoryError en r1, r3, r5, r2 | 08:02:00–08:21:02 |
| Duplicar instancias (3→6) y heap (1→2 GB) no resolvió (errores 21 %, nuevo OOM) | 08:06, 08:08, 08:12, 08:21 |
| La app cortó a los 3 s y reintentó `a91c-5521`; r1 se había reiniciado sin la caché y creó otro reembolso | 08:02:47, 08:03:10, 08:03:12 → INC-8834 (FE-99812 dos veces) |
| Deducible por póliza aplicado a una colectiva: 180.000 × 90 % = 162.000 sin descontar el deducible de la empleada | INC-8830 (08:31:45), confirmación de negocio 09:05:30 |
| El cuerpo con documento, CIE-10 y cuenta quedó en logs (Ley 1581) | 08:02:31 `DEBUG http cuerpo …` |
| Hipótesis descartadas: BD (`cpu_db` ≤ 46 %, consultas pequeñas en 4–5 ms), SPT (`spt_p95` 310–330 ms estable), falta de instancias o de heap (escalar no ayudó), volumen de tráfico (tras rollback, 181 rpm con p95 520 ms y 0 % de errores) | 08:04–08:44 |
| La 2.8.4 tampoco es correcta: calcula el deducible por asegurado también en familiares | 09:05:30 |

**Causa raíz**: la versión 2.9.0 reemplazó un acumulado persistido O(1) por un cálculo que carga en memoria toda la historia de la póliza en cada solicitud; con la póliza colectiva más grande (412.000 reembolsos) en jornada de radicación, cada solicitud tomaba > 2 s y cientos de MB, el heap se agotó, las instancias se reiniciaron y los reintentos de la app (corte a 3 s) se procesaron de nuevo porque la idempotencia vivía en memoria. En la misma versión, la regla "deducible por póliza" se aplicó sin distinguir el tipo de póliza.

### 9.2 Mecanismo concreto que lo impide

| Causa | Mecanismo del diseño | Dónde |
|---|---|---|
| Cálculo en línea sobre 412.000 filas → memoria y latencia | Acumulados persistidos por año póliza; la decisión lee **2 filas por PK** con bloqueo; ninguna consulta recorre `reembolso` | `acumulado_deducible`, `acumulado_asegurado`, `AcumuladoAdapter` |
| Deducible por póliza en colectivas (INC-8830) | Ámbito decidido por tipo: FAMILIAR → póliza, COLECTIVA → asegurado; prueba de regresión con los números de INC-8830 (debe dar 0, no 162.000) | `ReembolsoUseCase` (un método), `ReembolsoUseCaseTest` |
| Idempotencia en memoria, perdida al reiniciar y no compartida entre 3 instancias sin afinidad (INC-8834) | Clave en `reembolso.clave_idempotencia` con índice único, en la misma transacción que el reembolso; válida para cualquier instancia y cualquier reinicio | `ux_reembolso_clave_idempotencia`, `ReembolsoUseCase` paso 4 y 8 |
| Doble envío de la misma factura con otra clave | Índice único parcial de factura aprobada → 409 | `ux_reembolso_factura_aprobada` |
| Doble pago al reintentar | Outbox transaccional + `referenciaCliente` determinística + GET antes de reenviar tras ambigüedad | `pago_pendiente`, `PagoUseCase` |
| Datos sensibles en logs | Sin log de cuerpos, `@ToString.Exclude`, cifrado en reposo, prueba con `CapturedOutput` | §6 |
| Escalar no ayudaba | El costo por solicitud es constante (no depende del tamaño de la póliza); el pago al SPT no está en la ruta crítica | §3, §5 |

### 9.3 Escenarios de concurrencia paso a paso

**A. Dos solicitudes simultáneas de la misma familia (deducible compartido).** POL-101, año 2026-08-01, `deducible_consumido = 350.000` (quedan 50.000). ASE-01 (r1) y ASE-03 (r2) radican cada uno una factura de 200.000 al mismo tiempo.

| t | r1 (ASE-01) | r2 (ASE-03) |
|---|---|---|
| 1 | BEGIN; `INSERT … ON CONFLICT DO NOTHING` (la fila existe, no hace nada) | BEGIN; ídem |
| 2 | `SELECT … FOR UPDATE` (POLIZA, POL-101) → obtiene el bloqueo, lee 350.000 | `SELECT … FOR UPDATE` → **espera** |
| 3 | bloquea tope de ASE-01; aplica 50.000; reembolsa (150.000 × 80 %) = 120.000; INSERT reembolso + outbox; UPDATE acumulados (400.000) | espera |
| 4 | COMMIT → libera | obtiene el bloqueo y lee **400.000** (último confirmado) |
| 5 | — | aplica 0; reembolsa 200.000 × 80 % = 160.000; COMMIT |

Sin bloqueo, ambos leerían 350.000 y aplicarían 50.000 cada uno: se descontarían 100.000 de deducible cuando solo quedaban 50.000 (un asegurado recibe 40.000 de menos). Con el orden fijo deducible → tope no hay interbloqueo posible.

**B. Colectiva grande en jornada de radicación.** 200 solicitudes/min de 3.800 empleados distintos de POL-C-0412: cada una bloquea solo `(ASEGURADO, ASE-x, año)` y `(ASE-x, año)`; no compiten entre sí. Cada transacción hace ~8 sentencias por PK (pocos ms). No hay lectura de las 412.000 filas.

**C. Reintento con la misma `Idempotency-Key` mientras la primera sigue en curso** (lo que pasó con `a91c-5521`). La app envía K a r1; a los 3 s corta y reenvía K; el balanceador lo manda a r2.

| t | r1 | r2 |
|---|---|---|
| 1 | busca K → no existe; BEGIN; bloquea acumulados de ASE-x | — |
| 2 | (lento) | busca K → no existe (r1 no ha confirmado); BEGIN; `FOR UPDATE` sobre la misma fila → **espera** |
| 3 | INSERT reembolso con K; COMMIT | obtiene el bloqueo; lee los acumulados ya actualizados; calcula; INSERT reembolso con K → **violación de `ux_reembolso_clave_idempotencia`** |
| 4 | responde 201 (la app ya no escucha) | ROLLBACK (deshace sus UPDATE de acumulados y su outbox); relee K → existe con la misma huella → responde **201 con el mismo id** |

Si r1 se reinicia en t2 (como r1 a las 08:03:10), su transacción se aborta en la BD: no queda ni reembolso ni acumulado ni outbox; r2 procesa la solicitud **una sola vez**. La idempotencia no depende de la memoria de ninguna instancia.

**D. El SPT crea la orden y responde 503.** Outbox: `PENDIENTE → VERIFICAR` (backoff). Siguiente ciclo: `GET ?referenciaCliente=RB0009` → encuentra `OP-…` → `ENVIADA`. No hay segundo POST. Si la instancia muere justo después del POST, el *lease* vence en 60 s, otra instancia lo reclama como `PENDIENTE`, envía POST y recibe 409 con el `ordenId` original (dentro de 24 h) → `ENVIADA`.

## 10. Arquitectura por capas

### 10.1 Gateways (solo operaciones usadas)

```java
// asegurado
Mono<Asegurado> consultarAsegurado(String aseguradoId);            // con su Poliza; sin documento ni cuenta
Mono<DatosPago> consultarDatosPago(String aseguradoId);            // descifrados; solo PagoUseCase

// reembolso
Mono<String> siguienteId();                                          // RB-%04d desde reembolso_seq
Mono<Reembolso> registrarReembolso(Reembolso reembolso);             // INSERT (nunca save)
Mono<Reembolso> consultarReembolso(String id);
Mono<Reembolso> consultarPorClaveIdempotencia(UUID clave);
<T> Mono<T> enTransaccion(Supplier<Mono<T>> operacion);              // TransaccionGateway

// acumulado
Mono<AcumuladoDeducible> bloquearDeducible(AmbitoDeducible ambito, String ambitoId, LocalDate desde);
Mono<AcumuladoAsegurado> bloquearAcumuladoAsegurado(String aseguradoId, LocalDate desde);
Mono<Void> sumarDeducible(AcumuladoDeducible acumulado, long aplicado, long deducibleAnual);
Mono<Void> sumarReembolsado(AcumuladoAsegurado acumulado, long valor, long topeAnual);
Mono<AcumuladoDeducible> consultarDeducible(AmbitoDeducible ambito, String ambitoId, LocalDate desde);   // sin bloqueo
Mono<AcumuladoAsegurado> consultarAcumuladoAsegurado(String aseguradoId, LocalDate desde);            // sin bloqueo

// pago
Mono<Void> registrarPagoPendiente(PagoPendiente pago);
Mono<Boolean> reservarCupoEnvio();                                   // UPDATE control_envio_spt
Flux<PagoPendiente> reclamarPendientes(int cupo, Duration lease);    // SKIP LOCKED
Mono<Void> registrarEnvioConfirmado(PagoPendiente pago, String ordenId);   // pago + reembolso en una tx
Mono<Void> reprogramar(PagoPendiente pago, EstadoEnvio estado, Instant proximo, String error, boolean cuentaIntento);
Mono<Void> marcarFallido(PagoPendiente pago, String error);
Mono<ResultadoEnvio> enviarOrdenPago(OrdenPago orden);               // PagoConsumerGateway
Mono<ResultadoEnvio> consultarOrdenPorReferencia(String referenciaCliente);
```

### 10.2 Excepciones de dominio

| Excepción | HTTP | Mensaje (sin datos sensibles) |
|---|---|---|
| `CampoObligatorioException(recurso, campos)` | 400 | `Reembolso: los siguientes campos son obligatorios: a, b` |
| `CampoInvalidoException(recurso, Map campo→motivo)` | 400 | `Reembolso: campos inválidos: valorFactura (debe ser mayor que cero)` |
| `RecursoNoEncontradoException(recurso, id)` | 404 | `Asegurado no encontrado con identificador: ASE-99` |
| `RecursoDuplicadoException(recurso, id)` | 409 | `Factura ya reembolsada con identificador: 900123456/FE-1` |
| `ClaveIdempotenciaReutilizadaException(clave)` | 422 | `La Idempotency-Key ya se usó con una solicitud distinta` |
| `RestriccionUnicaException` | — (la interpreta el caso de uso; si escapa → 500) | — |

### 10.3 Diagrama de dependencias

```
         HTTP (app asegurados)                 reloj (@Scheduled)
                 │                                     │
   entry_points/reactive_web/{reembolso,acumulado}   entry_points/scheduler/pago
     + security (token) + exception                    │
                 │                                     │
                 ▼                                     ▼
   domain/usecase: ReembolsoUseCase, AcumuladoUseCase, PagoUseCase
                 │  (solo interfaces de domain/model/*/gateway)
                 ▼
   domain/model: poliza, asegurado, reembolso, acumulado, pago, exception
                 ▲  (implementan los gateways)
                 │
   driven_adapters/reactive_repository/{asegurado,reembolso,acumulado,pago}_r2dbc ──► PostgreSQL
   driven_adapters/reactive_repository/cifrado (AES-GCM, V3 Flyway)
   driven_adapters/reactive_web/pago/SptConsumerAdapter ───────────────────────────► SPT / spt-simulador

   application/UsecaseConfig, TransformerConfig: crean y conectan (Clock America/Bogota)
```

### 10.4 Configuración (`application.yml`, sin secretos con valor por defecto)

```yaml
spring:
  application.name: reembolsos
  r2dbc:
    url: ${DB_R2DBC_URL:r2dbc:postgresql://localhost:5433/reembolsos}
    username: ${DB_USUARIO:reembolsos}
    password: ${DB_CLAVE}
    pool: { initial-size: 5, max-size: 20 }
  flyway:
    url: ${DB_JDBC_URL:jdbc:postgresql://localhost:5433/reembolsos}
    user: ${DB_USUARIO:reembolsos}
    password: ${DB_CLAVE}
    group: true
  jackson.deserialization.accept-float-as-int: false
app:
  zona-horaria: America/Bogota
  plazo-solicitud-dias: 90
  seguridad.token-servicio: ${APP_TOKEN_SERVICIO}
  cifrado.clave-v1: ${CIFRADO_CLAVE_V1}
spt:
  url: ${SPT_URL:http://localhost:8090}
  api-key: ${SPT_API_KEY}
  timeout: 10s
  intervalo-envio: 1s
  max-llamadas-por-segundo: 5
  lease: 60s
  max-intentos: 12
  backoff-inicial: 30s
  backoff-maximo: 30m
  horario: { dias: MONDAY-SATURDAY, apertura: "06:00", cierre: "20:00" }
logging.level:
  reactor.netty: WARN
  org.springframework.web: INFO
```

`docker-compose.yml` define valores **solo de desarrollo local** (marcados como tales) para que `docker compose up` funcione con un comando; `.env.example` documenta las variables; `.env` va a `.gitignore`.

## 11. Principios SOLID y patrones

| Principio / patrón | Clases | Por qué |
|---|---|---|
| S — Responsabilidad única | `ReembolsoController` (HTTP), `ReembolsoUseCase` (reglas), `AcumuladoAdapter` (SQL de bloqueo), `CifradorAesGcm` (cripto), `SptConsumerAdapter` (HTTP SPT), `PagoScheduler` (disparo) | cada una cambia por una sola razón |
| O — Abierto/cerrado | ámbito del deducible en un método; nuevo estado de envío = nueva transición sin tocar el adapter | cambiar la regla no toca SQL ni esquema |
| L — Liskov | cualquier `AcumuladoGateway` (R2DBC o mock) respeta "devuelve la fila bloqueada, nunca vacío" | pruebas con mocks válidas |
| I — Segregación | `AseguradoGateway.consultarAsegurado` (sin datos sensibles) vs `consultarDatosPago`; `PagoPendienteGateway` vs `PagoConsumerGateway` | el flujo de decisión nunca ve documento ni cuenta |
| D — Inversión | casos de uso dependen de interfaces; `TransaccionGateway` abstrae `TransactionalOperator` | el dominio no importa Spring/R2DBC |
| Hexagonal (puertos y adaptadores) | `domain/model/*/gateway` + `driven_adapters` + `entry_points` | |
| Value Object | `AnioPoliza` (inmutable, calculado por `Poliza.anioPolizaDe`) | regla de calendario con casos borde, probada aislada |
| Unit of Work | `TransaccionGateway.enTransaccion` | reembolso + acumulados + outbox: todo o nada |
| Transactional Outbox | `pago_pendiente` + `PagoUseCase` + `PagoScheduler` | entrega garantizada al SPT sin llamada síncrona |
| Competing Consumers | `FOR UPDATE SKIP LOCKED` + lease | 3 instancias sin doble envío |
| Idempotent Receiver | `clave_idempotencia` única + huella | reintentos de la app |
| State machine | `EstadoEnvio` en `PagoUseCase` | transiciones explícitas y probadas |
| Template Method | `Consumer` base / `SptConsumerAdapter` | del skill |
| Adapter, Repository, DTO, Mapper, Builder | adapters, `ReembolsoRepository`, DTOs, MapStruct, Lombok | del skill |
| **No** se usan: Strategy por tipo de póliza (una sola diferencia: el ámbito; un `if` basta), Circuit Breaker (el outbox ya aísla el fallo), caché | | YAGNI |

`ReembolsoUseCase` tiene 6 dependencias (`ReembolsoGateway`, `AseguradoGateway`, `AcumuladoGateway`, `PagoPendienteGateway`, `TransaccionGateway`, `Clock`): por encima del umbral de alerta (4–5). Se acepta porque es el orquestador (Facade) de la única operación de escritura y las alternativas (fusionar gateways) violarían ISP.

## 12. Riesgos y tradeoffs

| Riesgo | Clasificación | Mitigación |
|---|---|---|
| Acumulados desalineados con `reembolso` (error manual, migración) | Probable a largo plazo | Todo en una transacción; consulta de conciliación `SUM` por año póliza (documentar en RIESGOS.md); columna `anio_poliza_desde` en reembolso permite reconstruir |
| `reembolso_seq` con huecos (rollbacks) | Confirmado (comportamiento de secuencias) | aceptable: el id no es consecutivo legal |
| Hot row en familiares | Hipótesis de bajo impacto | ≤ 7 asegurados por póliza; transacción de ms |
| Huella distinta por normalización (espacios, mayúsculas) | Probable | `trim` en todos los campos; prueba |
| El SPT responde 503 `FUERA_DE_HORARIO` y la orden sí se creó | Hipótesis (contrato no lo excluye explícitamente) | S-14; el GET de verificación en VERIFICAR lo cubriría si se decide tratarlo como ambiguo |
| Clave de cifrado perdida = datos ilegibles | Confirmado | gestión de secretos fuera del alcance; prefijo de versión para rotar |
| Valores de desarrollo en `docker-compose.yml` | Confirmado | marcados "solo local"; producción por variables reales |
| `@Scheduled` reactivo / `JavaMigration` como bean / `accept-float-as-int` en Jackson 3 | Probable | verificar en Fases 1, 6 y 8 (ver §0) |
| Sin prueba automática de concurrencia si no se aprueba Testcontainers | Confirmado | escenario A/C cubierto por diseño y por prueba manual con 2 `curl` paralelos; Testcontainers en P2 |
