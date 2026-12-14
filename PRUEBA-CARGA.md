<!-- Generado por CargaRadicacionTest (.\mvnw.cmd test -Pcarga) y copiado de target/carga/resultado-carga.md -->
# Resultado de la prueba de carga — POST /reclamaciones

Fecha: 2026-12-13T22:51:54 · Equipo: 8 núcleos lógicos, heap máx. 6088 MB · Java 21.0.12+7-LTS-205
Datos: póliza de flota con 11.400 vehículos y 1.214.000 reclamaciones aprobadas (carga de datos: 32 s).
Base de datos H2 en memoria (modo PostgreSQL), pool de 20 conexiones, una sola instancia.
Cliente y servidor en la misma JVM y el mismo equipo (HTTP real por localhost).
Simulador de la PTA: latencia 300-1200 ms, 1 % de respuestas de 11 s, 5 % de 503; procesador de órdenes encendido.
Mezcla: 70 % daños parciales, 10 % daños con pérdida total, 10 % hurto, 3 % reenvíos con el mismo Idempotency-Key.
Modelo abierto: tasa fija; el cliente corta a los 6 s como los canales. 20 s de calentamiento no medidos.

Consulta por aviso sobre los mismos datos:
- reclamaciones-legacy 4.2.0 (`SELECT indemnizacion ... WHERE poliza_id=? AND estado='APROBADO'`): 1.214.000 filas transferidas, 834 ms.
- Este servicio (`SELECT MIN(ocurrencia) ... WHERE placa=? AND tipo_perdida='TOTAL' AND estado='APROBADO'`): 1 fila, 0,23 ms en promedio (1000 consultas).

| Fase | Solicitudes | p50 ms | p95 ms | p99 ms | máx ms | 201 | otros | cortes 6 s |
|---|---|---|---|---|---|---|---|---|
| objetivo 300/min | 300 | 9 | 13 | 18 | 56 | 300 | 0 | 0 |
| doble del pico 600/min | 300 | 9 | 12 | 12 | 14 | 300 | 0 | 0 |

Órdenes en la PTA al terminar (procesador en segundo plano, límite 2 solicitudes/s): 112 creadas, 412 pendientes, 0 en revisión manual.
