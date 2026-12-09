# Riesgos técnicos

Escala: Alta / Media / Baja. Estado de la solución: Parte 1 implementada y probada; Parte 2 diseñada, no implementada.

| # | Riesgo | Prob. | Impacto | Mitigación |
|---|---|---|---|---|
| R-01 | **Los aprobados no se pagan**: el outbox se registra, pero no existe el proceso que envía al SPT (Parte 2 sin implementar). | Alta | Alto | Diseño listo (`docs/DISENO.md` §5): outbox con `SKIP LOCKED`, cupo de 5 rps, consulta GET antes de reenviar. Los pagos quedan `PENDIENTE` sin perderse. |
| R-02 | **Doble pago en el SPT** tras un 503/timeout cuando la orden sí se creó, o tras más de 24 h (el SPT deja de deduplicar). | Media | Alto | `referenciaCliente` determinística (id sin guion) y estado `VERIFICAR`: `GET ?referenciaCliente` antes de reenviar. No enviar fuera de horario. |
| R-03 | **Superar 5 rps del SPT** con 3 instancias (o al escalar). | Media | Medio | Cupo global en una fila de BD (`control_envio_spt`) con `UPDATE` atómico, independiente del número de instancias. |
| R-04 | **Datos sensibles en claro en la BD** (documento, cuenta, diagnóstico) hasta implementar el cifrado. | Alta | Alto | AES-256-GCM en adapters con clave por variable de entorno (D-21); ya no se loguean cuerpos ni se devuelve el diagnóstico. |
| R-05 | **Contención de bloqueo** en una familiar con muchas solicitudes simultáneas (comparten la fila del deducible); una espera larga choca con el corte de 3 s de la app. | Baja | Medio | Transacción corta (≈ 8 sentencias por PK); máximo 7 asegurados por familia; en colectivas cada asegurado bloquea su propia fila. El reintento es idempotente. Pendiente: `lock_timeout`. |
| R-06 | **Acumulados desalineados** con `reembolso` si alguien escribe por fuera del caso de uso (scripts, reprocesos). | Baja | Alto | Única ruta de escritura transaccional. Pendiente: consulta de conciliación programada con alerta. |
| R-07 | **Acumulados iniciales de la semilla** son la suma de la muestra (S-05), no la historia real (p. ej. POL-101). | Media | Medio | Supuesto documentado; en producción se cargan con una reconstrucción como la de 08:41 del incidente. |
| R-08 | **Rendimiento no medido**: no hay prueba de carga del POST (meta p95 ≤ 600 ms a 200/min). | Media | Medio | Diseño O(1) por solicitud; pool R2DBC de 20. Pendiente: k6 `constant-arrival-rate` (D-34). |
| R-09 | **Concurrencia sin prueba automática**: solo se verificó a mano (10 solicitudes paralelas). | Media | Alto | Diseño (DISENO §9.3) + prueba manual repetible. Pendiente: Testcontainers. |
| R-10 | **Crecimiento de `reembolso`** (≈ 7.000 filas/día) e índices de idempotencia sin expiración. | Alta | Bajo | Índices únicos por clave; ninguna consulta de la ruta crítica recorre la tabla. Pendiente: política de retención de claves. |
| R-11 | **Token de servicio único y estático**: si se filtra, da acceso total; sin rotación. | Baja | Alto | Comparación en tiempo constante, sin valor por defecto, arranque fallido si falta (D-41). Pendiente: rotación con dos tokens válidos. |
| R-12 | **Cambio de reglas de negocio** (ámbito del deducible), como pasó en 2.9.0 y 2.8.4. | Media | Alto | Ámbito decidido en un solo lugar (`ClaveDeducible.de`) con prueba de regresión INC-8830. |
| R-13 | **"Un solo comando"** levanta solo Postgres; la app corre con `bootRun`. | Alta | Bajo | Documentado en README; meter la app al compose es la Fase 7. |
