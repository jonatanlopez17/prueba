# Servicio de reclamaciones — Rodamar Seguros

Servicio que radica y liquida los avisos de siniestro de autos (planes TOTAL y PERDIDAS_TOTALES) y crea las órdenes de reparación en la Plataforma de Talleres Aliados (PTA).

- Java 21 · Spring Boot 4.2 (Spring MVC, Data JPA, Validation, Flyway, Actuator, Scheduling)
- Base de datos relacional: H2 en memoria en modo PostgreSQL para el entorno local y las pruebas. El SQL de las migraciones es compatible con PostgreSQL.
- Maven Wrapper (no hace falta instalar Maven: descarga Maven 3.10 la primera vez).

## Requisitos

- JDK 21 (probado con 21.0.12). `JAVA_HOME` debe apuntar a él:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12"
```

## Ejecutar las pruebas (un solo comando)

```powershell
.\mvnw.cmd test
```

En Linux o macOS: `./mvnw test`.

Corre 97 pruebas:

| Clase | Qué cubre |
|---|---|
| `dominio/LiquidadorTest` | Reglas de la sección 4.3, sin Spring ni base de datos. Reproduce las 9 filas semilla R-0001..R-0009 y los casos límite (umbral del 75 %, deducible mínimo, plazo de 3 días, vigencia inclusiva, pérdida total previa). |
| `api/ReclamacionesApiTest` | Los 3 endpoints contra H2 con los datos semilla y un reloj fijo (2026-11-13 10:00, hora de Colombia): 401, 400, 404, 201, idempotencia (incluido 422 con otro cuerpo), datos personales cifrados en la base de datos y ausentes de las respuestas. |
| `pta/PtaContratoTest` | **Prueba de contrato** con la PTA: cada llamada del cliente se compara en modo estricto con el contrato de la sección 4.2 (ruta, método, encabezados, campos exactos, sin campos de más) y cada respuesta del contrato (201, 401, 409, 422, 429, 503, corte por tiempo) se interpreta como corresponde. |
| `pta/ProcesadorOrdenesTest` | Resiliencia con una PTA falsa en memoria: 503 o caída de la instancia tras crear la orden sin duplicar, 409, falta de cupo, mantenimiento, límite, espera exponencial, reintentos agotados, bloqueo de líder. |
| `pta/IntegracionSimuladorPtaTest` | Extremo a extremo por HTTP real contra el simulador: orden creada, 503 tras crear y corte por tiempo sin duplicar, mantenimiento, límite de 2/s y que los logs no contengan datos personales. |

## Prueba de carga (verificación no funcional)

```powershell
.\mvnw.cmd test -Pcarga
```

Tarda unos 3 minutos. Carga una flota con el volumen de POL-F-7001 (11.400 vehículos, 1.214.000 reclamaciones aprobadas) y envía POST /reclamaciones a 300 y a 600 por minuto, con la PTA simulada y el procesador de órdenes encendidos. Falla si la p95 a 300/min supera 800 ms. El resultado se escribe en `target/carga/resultado-carga.md`; la última medición está en [PRUEBA-CARGA.md](PRUEBA-CARGA.md) (p95 de 13 ms a 300/min).

## Documentos

| Archivo | Contenido |
|---|---|
| [DECISIONES.md](DECISIONES.md) | Supuestos y decisiones con sus alternativas; qué se probó y qué no |
| [INCIDENTE.md](INCIDENTE.md) | Análisis del incidente del 12-nov: cronología, hipótesis descartadas, causa raíz, impacto y prevención |
| [RIESGOS.md](RIESGOS.md) | Riesgos técnicos con probabilidad, impacto y mitigación |
| [GUIA-EXTENSION.md](GUIA-EXTENSION.md) | Cómo agregar `POST /reclamaciones/{id}/ampliacion` |
| [PRUEBA-CARGA.md](PRUEBA-CARGA.md) | Resultado y condiciones de la prueba de carga |
| [MEJORAS.md](MEJORAS.md) | Oportunidades de mejora en arquitectura limpia y seguridad, con prioridad y hoja de ruta |

## Ejecutar el servicio (un solo comando)

```powershell
.\mvnw.cmd spring-boot:run
```

Arranca en `http://localhost:8080` con el perfil `local`: H2 en memoria, migraciones, datos semilla de la sección 4.1 y el **simulador de la PTA** en el mismo proceso (`/pta/v1/...`). Tokens de canal de desarrollo: `token-local-app` y `token-local-linea`.

Unos segundos después de radicar una pérdida parcial, `GET /reclamaciones/{id}` muestra `estadoOrden` en `CREADA` con `ordenId` y `codigoTaller`.

### Ejemplos

```powershell
$h = @{ Authorization = "Bearer token-local-app"; "Idempotency-Key" = [guid]::NewGuid().ToString() }
$cuerpo = '{"placa":"TGY051","amparo":"DANOS","ocurrencia":"2026-11-12T15:33:00-05:00","ciudad":"Bogotá","valorReparacion":3100000,"descripcion":"granizo","celularContacto":"3204417756","conductor":{"tipoDocumento":"CC","documento":"79884123","nombre":"Wilson Caicedo Prieto"}}'
# Windows PowerShell 5.1 envía el texto en Latin-1: se envían los bytes en UTF-8.
$r = Invoke-RestMethod -Method Post http://localhost:8080/reclamaciones -Headers $h -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes($cuerpo))
$r
```

```powershell
Invoke-RestMethod "http://localhost:8080/reclamaciones/$($r.id)" -Headers @{ Authorization = "Bearer token-local-app" }
```

```powershell
Invoke-RestMethod "http://localhost:8080/vehiculos/KLM705/cobertura?fecha=2026-10-30" -Headers @{ Authorization = "Bearer token-local-app" }
```

## Endpoints

| Método y ruta | Respuestas |
|---|---|
| `POST /reclamaciones` (encabezados `Authorization`, `Idempotency-Key`) | 201 con la liquidación (un reenvío con la misma clave devuelve la misma reclamación y `Idempotent-Replayed: true`); 422 si la clave ya se usó con otro cuerpo; 400 cuerpo inválido; 404 placa inexistente; 401 |
| `GET /reclamaciones/{id}` | 200 (con `estadoOrden`, `ordenId`, `codigoTaller`); 404; 401 |
| `GET /vehiculos/{placa}/cobertura?fecha=AAAA-MM-DD` | 200 (sin `fecha` usa la fecha actual en Colombia); 400 fecha inválida; 404; 401 |
| `GET /actuator/health` | 200, sin token |

Los errores usan el formato `application/problem+json` (RFC 9457) y nunca devuelven los valores rechazados.

## Cómo se crea la orden en la PTA

1. `POST /reclamaciones` guarda la reclamación con `estadoOrden = PENDIENTE` en la misma transacción y responde. No llama a la PTA.
2. `ProcesadorOrdenes` corre cada segundo en todas las instancias, pero solo trabaja la que tiene el bloqueo `ordenes-pta` (tabla `bloqueo_tarea`). Así se respeta el límite de 2 solicitudes/s de la PTA sumando las 4 instancias.
3. Para cada pendiente: consulta talleres (en caché 60 s), marca la reclamación como "por verificar", envía `POST /pta/v1/ordenes` al taller con más cupo y guarda `CREADA` con `ordenId` y `codigoTaller`.
4. Si la respuesta es incierta (corte por tiempo o 5xx), reprograma con espera exponencial. El siguiente intento consulta `GET /pta/v1/ordenes?numeroReclamacion=...` y adopta la orden si ya existe: no se duplica.
5. Sin cupo en ningún taller, `VALOR_INVALIDO` o 8 intentos fallidos → `REVISION_MANUAL`. El mantenimiento dominical y el 429 reprograman sin gastar intentos.

## Simulador de la PTA

Se activa con `pta-simulador.habilitado=true` (perfil `local`). Todo es configurable en `application-local.yml`: latencia mínima y máxima, probabilidad y duración de respuestas lentas (cola p99), probabilidad de 503 y fracción de 503 que ocurren después de crear la orden, límite por segundo (429), mantenimiento dominical (503 `MANTENIMIENTO`) y talleres con su cupo.

## Configuración (variables de entorno)

| Variable | Uso | Valor por defecto |
|---|---|---|
| `CANAL_TOKENS` | Tokens de servicio de los canales, separados por coma. Obligatoria: sin ella el servicio no arranca. | solo en `local`: `token-local-app,token-local-linea` |
| `CIFRADO_CLAVE` | Clave AES-256 en Base64 (32 bytes) para cifrar datos personales en la base de datos. Obligatoria. | solo en `local`: clave de desarrollo |
| `PTA_URL`, `PTA_CLIENT_ID`, `PTA_CLIENT_SECRET` | Conexión a la PTA. Obligatorias. | solo en `local`: el simulador en `http://localhost:8080` |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Conexión a la base de datos | H2 en memoria |
| `DB_POOL_MAX` | Tamaño máximo del pool de conexiones | 20 |

Otros parámetros de la PTA (límite por segundo, tiempos de espera, reintentos) están en `application.yml`.

## Estructura

```
src/main/java/co/rodamar/reclamaciones
├── dominio/       Reglas de liquidación (Liquidador, función pura) y enumeraciones
├── poliza/        Entidad Poliza
├── vehiculo/      Entidad Vehiculo, GET /vehiculos/{placa}/cobertura
├── reclamacion/   Entidad Reclamacion, POST y GET /reclamaciones
├── pta/           Integración con la PTA: cliente HTTP, procesador de órdenes, bloqueo de líder
├── ptasimulador/  Simulador de la PTA (solo con pta-simulador.habilitado=true)
├── seguridad/     Cifrado AES-256-GCM de datos personales y huella HMAC
├── api/           Manejo de errores (ProblemDetail)
└── config/        Reloj (hora de Colombia), filtro de token de canal
src/main/resources/db/migration   Esquema (Flyway), todos los ambientes
src/main/resources/db/seed        Datos semilla, solo perfiles local y test
```
