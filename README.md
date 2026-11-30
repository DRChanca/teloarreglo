# Teloarreglo

**Tú cuéntalo, que ya te lo arreglamos.**

Teloarreglo es una aplicación Android que conecta a quien tiene una avería en casa con profesionales autónomos
cercanos: fontaneros, electricistas, carpinteros, pintores, albañiles… Nace en Asturias y se ha desarrollado para
un programa universitario de emprendimiento.

> Todo lo que se ve en la demo funciona de verdad contra un servidor real, pero los profesionales son perfiles
> ficticios y los pagos son simulados.

---

## El problema

Cuando algo se rompe en casa aparecen siempre las mismas cuatro preguntas:

1. **¿Qué oficio necesito?** Muchas veces ni siquiera sabemos cómo se llama la pieza.
2. **¿Me fío de quien venga?**
3. **¿Cuánto me va a costar?**
4. **¿Cuándo viene?**

Al otro lado hay autónomos muy buenos que viven del boca a boca y pierden trabajos por no poder coger el teléfono
mientras trabajan.

## La solución

Teloarreglo ofrece **dos maneras** de encontrar a quien te lo arregle:

- **Eliges tú:** buscas por oficio y filtras por distancia, valoración y tiempo de respuesta.
- **Se lo cuentas a una IA:** **Avelino**, el consultor de Teloarreglo, entiende el problema con tus palabras y una
  foto. Te recomienda hasta tres profesionales y te explica por qué ha elegido a cada uno. Además te deja preparada
  la solicitud de cita, que envías tú.

A partir de ahí, todo el ciclo ocurre dentro de la app: cita, precio cerrado, pago, seguimiento de la llegada,
trabajo, reseña y garantía.

## Qué hace la app

### Para quien necesita un arreglo

| Funcionalidad | Qué aporta |
|---|---|
| Búsqueda con filtros | Lista de profesionales por oficio, distancia, valoración (4★ o más…) y tiempo de respuesta. |
| **Avelino (IA)** | Entiende texto y fotos, pregunta como mucho tres veces y recomienda hasta tres profesionales con su motivo. **La recomendación no se compra**: ni el plan ni el «Destacado» puntúan. |
| Chat privado | Mensajes, fotos y vídeos. No se comparte el teléfono ni la dirección hasta que hay cita. |
| Citas con precio cerrado | El profesional propone alcance, fecha, duración e importe. La cita solo se confirma si el cliente la acepta. |
| Pago integrado y **Protección** | Se paga en la app y el dinero queda retenido hasta que el trabajo está hecho. La Protección (5 % del pago) incluye 30 días de garantía y compensación si el profesional no se presenta. |
| **Ventana de llegada** | Durante la hora previa a la cita, el cliente ve en el mapa por dónde viene el profesional. Primero ve un círculo aproximado y, al acercarse, el punto exacto. A 100 m recibe el aviso «Tu profesional está cerca». No se guarda historial de recorridos. |
| Cambios durante el trabajo | Si aparece algo imprevisto, el profesional propone el cambio con su motivo por escrito. Solo vale si el cliente lo acepta. |
| Reseñas | Solo puede opinar quien ha tenido una cita real y cerrada. |

### Para el profesional

| Funcionalidad | Qué aporta |
|---|---|
| Perfil y agenda | Portada, servicios con precios orientativos, zona de trabajo y disponibilidad. |
| Solicitudes y propuestas | Recibe la solicitud con la foto y una zona aproximada del cliente, y responde con una propuesta cerrada. |
| **Asistente (IA)** | En el plan Pro Asistente, una IA prepara el borrador de la respuesta o de la propuesta completa, a partir de la conversación, sus precios y su agenda. El profesional lo revisa y decide: la IA propone, el profesional decide. |
| Estadísticas y Analíticas | Apariciones en búsquedas, conversaciones, citas, importes e ingresos del negocio. |
| Cobro íntegro | El profesional recibe el importe completo del trabajo: **0 % de comisión**. |

### Para el equipo de Teloarreglo

Un **panel de administración web** permite revisar los perfiles de profesionales, resolver incidencias y garantías y consultar el cuadro de ingresos.

La app está en **español, inglés, francés y alemán**.

## Modelo de negocio

Teloarreglo no cobra comisión sobre el trabajo. Tiene dos fuentes de ingresos:

1. **Suscripciones para profesionales:**
   - Gratis: estar en la app.
   - **Pro, 5 €/mes:** Estadísticas del mes.
   - **Pro Asistente, 15 €/mes:** además, el Asistente con IA y las Analíticas del negocio.
2. **Protección:** el cliente paga un 5 % de cada pago integrado (mínimo 1,50 €, máximo 50 €). Con ese dinero se llena
   un fondo que paga las garantías y las compensaciones.

*Ejemplo de la demo:* un trabajo de 60 € cuesta al cliente 63 €. El profesional recibe 60 € y los 3 € van al fondo de
Protección.

## Cómo está hecho

```mermaid
flowchart LR
    A[App Android<br/>Kotlin + Jetpack Compose] -->|Auth, datos, fotos| S[(Supabase<br/>PostgreSQL + Auth + Storage)]
    A -->|búsqueda, Avelino, Asistente| F[Edge Functions<br/>Deno / TypeScript]
    F --> S
    F -->|IA| C[Claude<br/>Anthropic]
    F -->|avisos push| M[Firebase Cloud Messaging]
    A --> G[Google Maps]
    P[Panel web<br/>React + Vite] --> S
```

| Pieza | Tecnología |
|---|---|
| App móvil | Kotlin, Jetpack Compose, supabase-kt, Google Maps |
| Servidor | Supabase: PostgreSQL con seguridad por filas (RLS), Auth, Storage y 70 migraciones versionadas |
| Lógica de servidor | Edge Functions en Deno/TypeScript: `avelino`, `assistant-draft`, `search-professionals` y `deliver-push` |
| Inteligencia artificial | Claude Haiku (Anthropic), usado por Avelino y por el Asistente del profesional |
| Avisos | Firebase Cloud Messaging |
| Panel de administración | React + TypeScript + Vite |

### Privacidad por diseño

- La **dirección y el teléfono** del cliente son privados hasta que hay cita. Antes, el profesional solo ve una zona
  aproximada.
- **Avelino nunca ve la dirección ni el teléfono**, solo el concejo.
- La ubicación del profesional solo se comparte si él lo elige, solo durante la ventana de llegada y sin guardar
  recorridos ([ADR 0002](docs/adr/0002-seguimiento-solo-en-ventana-de-llegada.md)).
- Cada consulta a la base se hace con la sesión de quien la pide. Las reglas de acceso viven en la base de datos, no
  solo en la app.

## Estructura del repositorio

```text
app/            App Android (Kotlin + Compose) y sus pruebas
supabase/       Migraciones SQL, pruebas pgTAP y Edge Functions
panel/          Panel de administración web (React)
web/            Páginas públicas (privacidad, verificación de correo)
scripts/        Compilación, instalación y pruebas de contrato contra el servidor
docs/           Especificación, contratos de cada función, decisiones (ADR) y comprobaciones
presentacion/   Presentación en vídeo del hackathon (escena 3D + capturas reales)
GLOSSARY.md     Vocabulario del dominio (cita, ventana de llegada, Protección…)
```

## Cómo probarla

**Requisitos:** Android Studio con el SDK 35, JDK 21 y un emulador con Android 8.0 (API 26) o superior.

1. Copia `.env.example` a `.env` y rellena la URL y la clave publicable del proyecto Supabase.
   El asistente `bash scripts/setup-supabase.sh` te guía paso a paso.
2. Compila e instala la variante de presentación:

   ```bash
   python3 scripts/android.py build --environment presentacion
   python3 scripts/android.py install --environment presentacion --serial emulator-5554
   ```

   También puedes abrir el proyecto en Android Studio, elegir la variante `presentacionDebug` y pulsar **Run ▶**.
3. Para ver a la vez los dos lados (cliente y profesional), usa dos emuladores con cuentas distintas.

La configuración completa está en la [guía de desarrollo](docs/desarrollo.md): base de datos, migraciones, datos de
demostración, dos emuladores y pruebas.

## Calidad

- **Pruebas unitarias** de la app en JVM (más de 500) y **pruebas de interfaz** con Compose.
- **Pruebas de la base de datos** con pgTAP: permisos, accesos indebidos, reglas de citas y pagos.
- **Pruebas de contrato** (`scripts/contract_*.py`): comprueban cada función contra el servidor real.
- **Integración continua** en GitHub: compilación, pruebas, lint, migraciones y pruebas de interfaz en Android 8 y 15.

## Documentación

| Documento | Contenido |
|---|---|
| [Especificación funcional](docs/especificacion.md) | Reglas de negocio acordadas |
| [Glosario](GLOSSARY.md) | Vocabulario del dominio |
| [Decisiones de arquitectura](docs/adr/) | Por qué se hizo así (ADR 0001–0005) |
| [Guía de desarrollo](docs/desarrollo.md) | Instalación, despliegue y pruebas en detalle |
| [Guion de la presentación](presentacion/GUION.md) | Lo que se cuenta en el vídeo del hackathon |
| `docs/*-contrato.md` | Contrato de cada funcionalidad (citas, pagos, Avelino, mapa…) |

## Presentación del hackathon

La carpeta [`presentacion/`](presentacion/) contiene el vídeo interactivo: a la izquierda, una escena 3D (Three.js)
cuenta la historia de una avería; a la derecha, el móvil muestra la app real grabada en los emuladores.

```bash
cd presentacion && python3 -m http.server 8765   # y abrir http://localhost:8765
```

Se maneja con → (siguiente), ↓ (otra captura de la misma escena) y F (pantalla completa).

## Autor

David Rodríguez Chanca. Repositorio: <https://github.com/DRChanca/teloarreglo>
