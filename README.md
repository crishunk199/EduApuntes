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
