# Incidente 3–4 de noviembre de 2026 — reembolsos-legacy 2.9.0

## Cronología (hora de Colombia)

| Hora | Hecho |
|---|---|
| 03/11 21:30 | Despliegue 2.8.4 → 2.9.0: deducible unificado por póliza, se retira `acumulado_asegurado`, acumulados calculados en línea desde `reembolso`, log del cuerpo de la solicitud. 3 instancias, heap 1 GB. |
| 04/11 07:30 | Normal: 22 rpm, p95 460 ms, heap ≈ 40 %. |
| 08:00 | Inicia la jornada de radicación de POL-C-0412 (3.800 asegurados, 412.000 reembolsos). |
| 08:01 | `findReembolsosByPoliza` carga 412.318 filas (1,8 s); el POST tarda 2,4 s. La misma consulta para una familiar: 14 filas, 4 ms. |
| 08:02 | 96 rpm, p95 2.650 ms, heap 77–84 %. Se loguea un cuerpo con documento, CIE-10 y cuenta. |
| 08:02:44–47 | Pausa de GC de 2,9 s; la app corta a los 3 s la clave `a91c-5521`. |
| 08:03:09–12 | OOM en r1, reinicio con la caché de idempotencia vacía; el reintento de `a91c-5521` crea otro reembolso (201). |
| 08:04–08:21 | OOM en r3, r5 y r2. Escalan a 6 instancias (08:06) y a 2 GB de heap (08:12): errores 5xx de 9 % a 21 %. |
| 08:31 | INC-8830: empleada de POL-C-0412 recibe 162.000 por una factura de 180.000, sin descontar su deducible. |
| 08:33 | INC-8834: dos reembolsos por la misma factura FE-99812 tras reintentar en la app. |
| 08:40–08:44 | Rollback a 2.8.4 y reconstrucción de `acumulado_asegurado` (96 s): 181 rpm, p95 520 ms, 0 % errores. |
| 09:05 | Negocio confirma: deducible por póliza en familiares y por asegurado en colectivas. La 2.8.4 lo calcula por asegurado en todas (también está mal). |
| 09:45 | Mitigado con rollback; causa raíz pendiente. |

## Hipótesis descartadas

| Hipótesis | Evidencia que la descarta |
|---|---|
| Base de datos saturada | `cpu_db` 37–46 % durante todo el incidente; la consulta de una familiar tarda 4–5 ms. |
| SPT lento | `spt_p95_ms` estable en 310–330 ms; el pago no causa los errores. |
| Falta de capacidad (instancias o heap) | Con 6 instancias y 2 GB los errores llegaron a 21 % y siguieron los OOM. |
| Volumen de tráfico | Tras el rollback, 181–190 rpm con p95 520 ms y 0 % de errores. |
| Fallo general del servicio | Solo las solicitudes de POL-C-0412 eran lentas; las de POL-F-20931 seguían en ≈ 400 ms. |

## Causa raíz

La 2.9.0 cambió un acumulado persistido (lectura de 1 fila) por un cálculo que carga en memoria toda la historia de la póliza en cada solicitud. Con la colectiva más grande en jornada de radicación, cada solicitud cargaba ≈ 412.000 filas: el heap se agotó, las instancias se reiniciaron y los reintentos de la app se procesaron dos veces porque la idempotencia vivía en memoria (perdida al reiniciar y no compartida entre instancias). En la misma versión, la regla "deducible por póliza" se aplicó también a colectivas.

Tres defectos con un mismo origen (2.9.0):
1. **Rendimiento:** cálculo en línea O(historia de la póliza) → OOM.
2. **Regla de negocio:** deducible por póliza en colectivas → INC-8830.
3. **Idempotencia en memoria:** reinicios + balanceador sin afinidad → doble reembolso (INC-8834).

Además, el log del cuerpo expuso datos sensibles (Ley 1581).

## Impacto

- 08:00–08:40: p95 de 2,6–6,4 s (meta: 600 ms) y 9–21 % de errores 5xx en la jornada pico; 5 OOM.
- Reembolsos de colectivas mal calculados (INC-8830, se pagó de más); los de POL-C-0412 de 08:00–08:40 quedaron en revisión.
- Reembolsos duplicados por reintentos (INC-8834).
- Documento, diagnóstico y cuenta de un asegurado en los logs.
- El rollback a 2.8.4 deja un error latente: deducible por asegurado en familiares (se paga de más en familias).

## Cambio concreto de esta solución que lo previene

| Defecto | Prevención | Dónde |
|---|---|---|
| Cálculo en línea | Acumulados persistidos por año póliza; cada decisión lee 2 filas por PK y nunca recorre `reembolso`. El costo por solicitud no depende del tamaño de la póliza. | `acumulado_deducible`, `acumulado_asegurado`, `AcumuladoAdapter` |
| Deducible mal aplicado | El ámbito se decide en un único punto según el tipo: FAMILIAR → póliza, COLECTIVA → asegurado. Prueba de regresión con los números de INC-8830 (da 0, no 162.000). | `ClaveDeducible.de`, `ReembolsoUseCaseTest.regresionINC8830…` |
| Carreras sobre los acumulados | `INSERT … ON CONFLICT DO NOTHING` + `SELECT … FOR UPDATE` en orden fijo (deducible → tope) dentro de una transacción. Probado a mano: 10 solicitudes en paralelo no superan el tope. | `AcumuladoAdapter`, `TransaccionAdapter` |
| Idempotencia en memoria | Clave con índice único en `reembolso`, en la misma transacción; vale para cualquier instancia y sobrevive a reinicios. Misma clave + otra solicitud → 422. | `ux_reembolso_clave_idempotencia` |
| Misma factura con otra clave | Índice único parcial de factura aprobada → 409. | `ux_reembolso_factura_aprobada` |
| Datos sensibles en logs | No se loguean cuerpos; `@ToString.Exclude` en campos sensibles; el diagnóstico no sale en el GET. | Entidades y DTOs |

Detalle de los escenarios de concurrencia paso a paso: `docs/DISENO.md` §9.3.
