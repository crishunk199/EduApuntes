# EduApuntes

App de Android para grabar tus clases por materia, ver en vivo lo que se está grabando y, al llegar a casa, que una IA gratuita (Google Gemini o Groq) te organice los apuntes.

## Cómo se usa
1. **Menú ☰ → Agregar y editar materias:** das de alta las materias del semestre, con nombre, semestre y color.
2. **Hoy:** tocas la materia que tienes (por ejemplo *Didáctica*), escribes el tema si quieres y empieza a grabar.
3. **Mientras graba:** ves el texto de lo que se va diciendo, **sin internet** (Vosk, modelo español de 39 MB). Al mismo tiempo se guarda el audio completo. Puedes apagar la pantalla.
4. **Terminar clase.**
5. **En casa:** cuando la tablet se conecta a Wi-Fi, las clases nuevas se mandan solas a la IA:
   - Whisper hace la transcripción buena con el audio completo.
   - La IA arma los apuntes: Resumen, Ideas clave, Conceptos, Autores y teorías, Ejemplos, Tareas y fechas, y Preguntas de repaso.
   - Te llega una notificación de "Apuntes listos".
6. Cada materia guarda sus clases. Con el botón compartir de la materia mandas **todos los apuntes del curso juntos**, útil para estudiar para el examen.
7. **Al terminar el semestre:** desde la materia (⋮) o desde *Mis materias* tocas **Archivar**. Pasa a **Cursos archivados**, agrupada por semestre, con todas sus clases. Se puede restaurar.

## Herramientas de estudio (v4)
- **Marcadores:** mientras grabas, ⭐ *Importante*, 📌 *Tarea* y ❓ *Duda*. La IA les da más peso y arma una sección de *Dudas para preguntar*. En la clase, tocas un marcador y el audio salta a ese momento.
- **Horario:** en ☰ → *Mi horario*. La pantalla Hoy te muestra "Ahora te toca…" y la grabas con un toque.
- **Diario de campo:** botón 📓 en Hoy. Grabas tu reflexión de prácticas y la IA la acomoda en este formato: datos generales, descripción, análisis, reflexión, propuestas y pendientes.
- **Por materia hay 5 pestañas:**
  - *Clases.*
  - *Guía de estudio:* panorama, temas, conceptos, autores, 10 preguntas de examen con respuesta y plan de 5 días.
  - *Glosario:* se arma solo con los conceptos de todas las clases.
  - *Autores:* referencias en APA 7. Hay que verificarlas.
  - *Tareas:* con fecha, se pueden marcar como hechas y agregar al calendario.
- **Próximas entregas** en la pantalla Hoy.
- **Buscador** en todas las clases, incluidos los cursos archivados. Si lo encuentra en el audio, te lleva al minuto exacto.
- **PDF tamaño carta** de una clase, de la guía, del glosario o de todos los apuntes de una materia.
- **Reproductor** del audio de cada clase.

## Novedades v5 (auditoría y funciones para mis clases)
**Para entregar trabajos**
- **Reporte con mi estilo** (pestaña *Reporte* de cada clase o diario): la IA escribe un reporte de clase o un análisis de la práctica con mis reglas de redacción (frase temática; 100–150 palabras y 4–5 oraciones por párrafo; oraciones de máx. 25 palabras; comas solo con marcadores; sin «en conclusión»). Se le puede dar un enfoque, por ejemplo «analízalo desde Bourdieu».
- **Revisor de redacción sin internet**: cuenta palabras y oraciones de cada párrafo y avisa qué no cumple o qué frase suena a IA. Si hay fallas, la IA corrige solo esos párrafos.
- **PDF con portada** tamaño carta: universidad, licenciatura, grupo, materia, título, «Presenta», «Asesor(a)», lugar y fecha; letra de 12, interlineado 1.5 y títulos en mayúsculas centrados. Los datos se llenan una vez en Ajustes → *Mis datos*, y el asesor en cada materia.

**Para estudiar**
- **Tarjetas de repaso** (pestaña *Repasar* de cada materia): salen solas de los conceptos de los apuntes y usan el sistema Leitner (lo que fallas regresa a la caja 1; lo que sabes se espera 1, 3, 7, 16 y 35 días).
- **Transcripción por tiempos**: tocar una frase lleva a ese momento del audio, y la frase que suena se resalta.
- **Velocidad** 1× a 2× y botón de −10 s en el reproductor.
- Los apuntes de cada clase toman en cuenta **el resumen de la clase anterior** de la materia y agregan «Relación con la clase anterior».
- Los **diarios de campo** usan los datos de mis prácticas (escuela, grado, grupo, comunidad).

**En clase**
- **Pausa** para el receso: no se graba ni cuenta el tiempo, y los marcadores siguen cayendo en el segundo correcto.

**Confiabilidad** (auditoría)
- Si Android cierra la app en plena clase, **la grabación ya no se pierde**: se guarda al disco cada 5 s y al abrir la app se repara sola.
- Los archivos se guardan de forma segura (temporal + renombrar): un cierre a la mitad ya no deja una clase «desaparecida».
- La transcripción en la nube **guarda cada parte**: si se cae el internet, sigue desde donde iba.
- Un error del micrófono ya no cierra la app.
- **Silero VAD** (C++, dentro de whisper.cpp): la transcripción en la tablet se salta los silencios y el ruido del salón, va más rápido e inventa menos frases.
- Avance de la transcripción en la notificación.
- Ajustes → *Espacio*: cuánto ocupan las grabaciones (≈115 MB/h) y opción de comprimirlas (≈5 veces menos) cuando ya tienen apuntes.
- Ajustes → *Que Android no detenga la app*: acceso directo para quitar la optimización de batería (importante en Huawei).
- Pruebas automáticas (JUnit) del revisor de redacción, las tarjetas y la reparación de grabaciones; corren en cada compilación.

## Transcribir sin internet (v4, whisper.cpp)
La transcripción buena también se puede hacer **en la tablet, sin subir el audio**, con [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (C++).
1. ☰ → **Ajustes** → *Transcribir en la tablet*: elige un modelo y descárgalo una vez (con internet).
   - **Rápido** (31 MB): para celulares sencillos.
   - **Equilibrado** (57 MB): recomendado para empezar.
   - **Mejor calidad** (181 MB): mejor ortografía, unas 3 veces más lento.
2. Toca **Medir velocidad**: transcribe 1 minuto de tu última clase y te dice cuánto tardaría una clase de 1 hora.
3. Activa **Usar la tablet para transcribir**. Al terminar cada clase se transcribe sola, sin internet, si la batería no está baja. También está el botón **Transcribir en la tablet** en cada clase.
4. Cuando hay Wi-Fi, la IA en la nube solo recibe el **texto** para armar los apuntes (no el audio).

Notas:
- Necesita un procesador ARM de 64 bits (todas las tablets y celulares de los últimos años).
- Una clase larga puede tardar varios minutos o más, según el modelo y la tablet. Conviene dejarla cargando.
- El código en C++ está en `app/src/main/cpp/`: `whisper_jni.cpp` es el puente con Kotlin (`WhisperLocal.kt`). whisper.cpp se descarga solo al compilar.

## Descargar

**[⬇ Descargar EduApuntes.apk](https://github.com/crishunk199/EduApuntes/releases/latest/download/EduApuntes.apk)**. Es la versión más nueva y se publica sola con cada cambio.

## Instalación
1. Abre el link de arriba en la tablet e instala el APK. Si pregunta, permite instalar apps de origen desconocido.
3. En la app, ☰ → **Ajustes**:
   - **Descargar modelo de voz** (39 MB, una sola vez, con internet).
   - Elige **Google Gemini** (recomendado: solo necesitas tu cuenta de Google). Abre <https://aistudio.google.com/apikey>, toca *Create API key*, pega la clave en la app, toca **Probar** y luego **Guardar**. Groq queda como alternativa.
4. En Huawei: Ajustes → Batería → Inicio de aplicaciones → EduApuntes en *manual* con todo activado.

## Notas
- El texto en vivo es un borrador rápido: sale sin acentos ni puntuación. La transcripción buena la hace Whisper en casa.
- Si no quieres subir el audio (por ejemplo, con datos móviles), en la clase toca **Rápido (sin subir audio)**. Organiza solo con el texto en vivo.
- Gemini y Groq gratis tienen límites por minuto y por día. La app espera y reintenta sola. Si se va el internet a medio proceso, WorkManager lo reintenta más tarde.
- El audio se manda a Groq para transcribirse. Avisa a tu profesor o grupo que estás grabando.
- Archivos: `Android/data/com.crishunk.eduapuntes/files/` (`materias.json` y la carpeta `clases/`).
