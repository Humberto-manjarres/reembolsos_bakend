-- Datos semilla del enunciado (§4.1). Documento y cuenta en claro: el cifrado (V3) es de la Parte 2.
INSERT INTO poliza (id, tipo, tomador, inicio_vigencia, fin_vigencia, porcentaje_reembolso, deducible_anual, tope_anual_asegurado) VALUES
('POL-101', 'FAMILIAR',  'Carolina Vega Ruiz',        '2024-08-01', '2027-07-31', 80, 400000, 20000000),
('POL-102', 'FAMILIAR',  'Mauricio Salas Peña',       '2025-02-15', '2027-02-14', 70, 600000, 12000000),
('POL-103', 'FAMILIAR',  'Diana Ospina León',         '2023-05-01', '2026-04-30', 80, 400000, 20000000),
('POL-900', 'COLECTIVA', 'Textiles del Norte S.A.S.', '2026-01-01', '2026-12-31', 90, 250000,  8000000);

INSERT INTO asegurado (id, poliza_id, tipo_documento, numero_documento, nombre, parentesco, estado, banco, tipo_cuenta, numero_cuenta) VALUES
('ASE-01', 'POL-101', 'CC', '52880114',   'Carolina Vega Ruiz',  'TITULAR',  'ACTIVO',   '1007', 'AHORROS',   '03218875410'),
('ASE-02', 'POL-101', 'CC', '80224519',   'Felipe Mora Díaz',    'CONYUGE',  'ACTIVO',   '1051', 'AHORROS',   '45500912873'),
('ASE-03', 'POL-101', 'CC', '1000456789', 'Sara Mora Vega',      'HIJO',     'ACTIVO',   '1007', 'AHORROS',   '03219940127'),
('ASE-04', 'POL-102', 'CC', '79345120',   'Mauricio Salas Peña', 'TITULAR',  'ACTIVO',   '1013', 'CORRIENTE', '60012347781'),
('ASE-05', 'POL-102', 'CC', '1019876543', 'Julián Salas Ríos',   'HIJO',     'RETIRADO', '1013', 'AHORROS',   '60098812340'),
('ASE-06', 'POL-103', 'CC', '43211876',   'Diana Ospina León',   'TITULAR',  'ACTIVO',   '1051', 'AHORROS',   '45512300981'),
('ASE-07', 'POL-900', 'CC', '1045678123', 'Andrea Lozano Pérez', 'EMPLEADO', 'ACTIVO',   '1007', 'AHORROS',   '03217712009'),
('ASE-08', 'POL-900', 'CE', '845120',     'Tomás Rendón Gil',    'EMPLEADO', 'ACTIVO',   '1023', 'AHORROS',   '77100456632');

-- S-04: los aprobados con valor > 0 ya los pagó el legacy (ENVIADA, sin fila en pago_pendiente).
INSERT INTO reembolso (id, asegurado_id, fecha_atencion, fecha_solicitud, tipo_gasto, numero_factura, valor_factura,
                       anio_poliza_desde, valor_deducible, valor_reembolsado, estado, motivo_rechazo, estado_pago) VALUES
('RB-0001', 'ASE-01', '2026-07-10', '2026-07-22', 'MEDICAMENTO',     'FE-30011',   320000, '2025-08-01', 120000,   160000, 'APROBADO',  NULL,             'ENVIADA'),
('RB-0002', 'ASE-01', '2026-08-20', '2026-08-25', 'CONSULTA',        'FE-41290',   250000, '2026-08-01', 250000,        0, 'APROBADO',  NULL,             'NO_APLICA'),
('RB-0003', 'ASE-02', '2026-09-14', '2026-09-30', 'EXAMEN',          'FE-52018',   100000, '2026-08-01', 100000,        0, 'APROBADO',  NULL,             'NO_APLICA'),
('RB-0004', 'ASE-02', '2026-06-01', '2026-10-05', 'EXAMEN',          'FE-28870',    90000, NULL,              0,        0, 'RECHAZADO', 'FUERA_DE_PLAZO', 'NO_APLICA'),
('RB-0005', 'ASE-04', '2026-03-03', '2026-03-20', 'HOSPITALIZACION', 'FE-10442', 17600000, '2026-02-15', 600000, 11900000, 'APROBADO',  NULL,             'ENVIADA'),
('RB-0006', 'ASE-05', '2026-01-20', '2026-02-02', 'CONSULTA',        'FE-07731',   150000, '2025-02-15', 150000,        0, 'APROBADO',  NULL,             'NO_APLICA'),
('RB-0007', 'ASE-07', '2026-05-11', '2026-05-19', 'EXAMEN',          'FE-19305',   400000, '2026-01-01', 250000,   135000, 'APROBADO',  NULL,             'ENVIADA'),
('RB-0008', 'ASE-08', '2026-10-28', '2026-11-02', 'CONSULTA',        'FE-61174',   180000, '2026-01-01', 180000,        0, 'APROBADO',  NULL,             'NO_APLICA');

-- S-05: acumulados = suma exacta de los aprobados de la muestra. Familiar por póliza, colectiva por asegurado.
INSERT INTO acumulado_deducible (ambito, ambito_id, anio_poliza_desde, deducible_consumido) VALUES
('POLIZA',    'POL-101', '2025-08-01', 120000),
('POLIZA',    'POL-101', '2026-08-01', 350000),
('POLIZA',    'POL-102', '2025-02-15', 150000),
('POLIZA',    'POL-102', '2026-02-15', 600000),
('ASEGURADO', 'ASE-07',  '2026-01-01', 250000),
('ASEGURADO', 'ASE-08',  '2026-01-01', 180000);

INSERT INTO acumulado_asegurado (asegurado_id, anio_poliza_desde, reembolsado) VALUES
('ASE-01', '2025-08-01',   160000),
('ASE-04', '2026-02-15', 11900000),
('ASE-07', '2026-01-01',   135000);
