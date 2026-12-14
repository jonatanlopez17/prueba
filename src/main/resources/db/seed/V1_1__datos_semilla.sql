-- Datos de ejemplo de la sección 4.1 del enunciado. Solo se cargan en los perfiles local y test
-- (spring.flyway.locations incluye classpath:db/seed); nunca en producción.

INSERT INTO poliza (id, plan, tipo, tomador, inicio_vigencia, fin_vigencia) VALUES
('POL-A-1201', 'TOTAL',            'INDIVIDUAL', 'Natalia Restrepo Gil',       DATE '2026-02-01', DATE '2027-01-31'),
('POL-A-1202', 'TOTAL',            'INDIVIDUAL', 'Andrés Felipe Mora Cuéllar', DATE '2025-11-15', DATE '2026-11-14'),
('POL-A-1203', 'PERDIDAS_TOTALES', 'INDIVIDUAL', 'Juliana Ospina Rey',         DATE '2026-06-01', DATE '2027-05-31'),
('POL-F-7001', 'TOTAL',            'FLOTA',      'Taxis Sabana S.A.S.',        DATE '2026-01-01', DATE '2026-12-31');

-- documento_propietario va cifrado (AES-256-GCM) con la clave de desarrollo de los perfiles local y test.
INSERT INTO vehiculo (placa, poliza_id, marca, linea, modelo, ciudad_circulacion, tipo_documento, documento_propietario, valor_asegurado, valor_comercial) VALUES
('JRT482', 'POL-A-1201', 'MAZDA',     '3 Touring',      2022, 'Medellín', 'CC', 'v1:SQe1NdcpOQi5X4CjaNI4QK4Csb5t7xQfxmwdmmBeimG7ldLL',   88000000, 81500000),
('KLM705', 'POL-A-1202', 'RENAULT',   'Duster Intens',  2019, 'Bogotá',   'CC', 'v1:yxoFH0bPY/fE+032SMUFyfVyFlNiu4rY6s6DLD7zjNdOEYTL',   62000000, 54300000),
('GHT219', 'POL-A-1203', 'CHEVROLET', 'Onix LT',        2023, 'Cali',     'CC', 'v1:GUPftWjyAie35+25wchbFlB7lUonF+uY3Q9ID+m1EJpUjOaCW2o=', 70000000, 66900000),
('TGW118', 'POL-F-7001', 'HYUNDAI',   'Grand i10 Taxi', 2021, 'Bogotá',   'CC', 'v1:BJ8IDy5MXJeUu5+9eDHs3YQ2jHpuHI8xAW50VFnFamlynYJ7',   52000000, 49800000),
('TGW342', 'POL-F-7001', 'HYUNDAI',   'Grand i10 Taxi', 2021, 'Bogotá',   'CC', 'v1:Z+SnO3GP6IllQBh66LWEnpfq//HPmKh9SgsUTMNhwun0C/7nGOQ=', 46000000, 49800000),
('TGX907', 'POL-F-7001', 'KIA',       'Picanto Taxi',   2020, 'Bogotá',   'CE', 'v1:rYKfkp3Xuc6aFh8wt3VJvuSTaFY0oAY2w/gWKe4aa9/jqw==',     52000000, 47200000),
('TGY051', 'POL-F-7001', 'HYUNDAI',   'Grand i10 Taxi', 2021, 'Bogotá',   'CC', 'v1:pGQjCxlXcdm9nf/TpHnTa/NhwKzBBf6WusUrNz7kvLY7zpOy',   52000000, 49800000);

-- Las reclamaciones históricas no traen número de negocio, idempotency key, ni estado de la orden:
-- se asigna RDM000000001..9 y estado_orden NO_APLICA cuando la regla lo determina; NULL (desconocido)
-- en las pérdidas parciales aprobadas, porque no se sabe si tienen orden en la PTA.
INSERT INTO reclamacion (id, numero_reclamacion, placa, poliza_id, ocurrencia, fecha_aviso, amparo, valor_reparacion, tipo_perdida, deducible_aplicado, indemnizacion, aviso_extemporaneo, estado, motivo_rechazo, estado_orden, creado_en) VALUES
('R-0001', 'RDM000000001', 'JRT482', 'POL-A-1201', TIMESTAMP '2026-03-14 18:10:00', DATE '2026-03-15', 'DANOS', 6400000,  'PARCIAL', 1000000, 5400000,  FALSE, 'APROBADO',  NULL,                          NULL,        TIMESTAMP '2026-03-15 00:00:00'),
('R-0002', 'RDM000000002', 'JRT482', 'POL-A-1201', TIMESTAMP '2026-08-22 07:45:00', DATE '2026-08-29', 'DANOS', 12800000, 'PARCIAL', 1280000, 11520000, TRUE,  'APROBADO',  NULL,                          NULL,        TIMESTAMP '2026-08-29 00:00:00'),
('R-0003', 'RDM000000003', 'KLM705', 'POL-A-1202', TIMESTAMP '2026-10-30 23:50:00', DATE '2026-11-01', 'DANOS', 44000000, 'TOTAL',   5430000, 48870000, FALSE, 'APROBADO',  NULL,                          'NO_APLICA', TIMESTAMP '2026-11-01 00:00:00'),
('R-0004', 'RDM000000004', 'KLM705', 'POL-A-1202', TIMESTAMP '2026-11-10 12:00:00', DATE '2026-11-10', 'DANOS', 3000000,  NULL,      NULL,    0,        FALSE, 'RECHAZADO', 'VEHICULO_CON_PERDIDA_TOTAL',  'NO_APLICA', TIMESTAMP '2026-11-10 00:00:00'),
('R-0005', 'RDM000000005', 'GHT219', 'POL-A-1203', TIMESTAMP '2026-07-05 16:30:00', DATE '2026-07-06', 'DANOS', 9500000,  'PARCIAL', NULL,    0,        FALSE, 'RECHAZADO', 'PERDIDA_PARCIAL_NO_CUBIERTA', 'NO_APLICA', TIMESTAMP '2026-07-06 00:00:00'),
('R-0006', 'RDM000000006', 'GHT219', 'POL-A-1203', TIMESTAMP '2026-05-28 21:00:00', DATE '2026-06-02', 'HURTO', NULL,     NULL,      NULL,    0,        TRUE,  'RECHAZADO', 'POLIZA_NO_VIGENTE',           'NO_APLICA', TIMESTAMP '2026-06-02 00:00:00'),
('R-0007', 'RDM000000007', 'TGW118', 'POL-F-7001', TIMESTAMP '2026-09-03 09:20:00', DATE '2026-09-03', 'DANOS', 4200000,  'PARCIAL', 1000000, 3200000,  FALSE, 'APROBADO',  NULL,                          NULL,        TIMESTAMP '2026-09-03 00:00:00'),
('R-0008', 'RDM000000008', 'TGW342', 'POL-F-7001', TIMESTAMP '2026-10-15 03:10:00', DATE '2026-10-16', 'HURTO', NULL,     'TOTAL',   4600000, 41400000, FALSE, 'APROBADO',  NULL,                          'NO_APLICA', TIMESTAMP '2026-10-16 00:00:00'),
('R-0009', 'RDM000000009', 'TGX907', 'POL-F-7001', TIMESTAMP '2026-11-12 15:40:00', DATE '2026-11-12', 'DANOS', 2600000,  'PARCIAL', 1000000, 1600000,  FALSE, 'APROBADO',  NULL,                          NULL,        TIMESTAMP '2026-11-12 00:00:00');
