# Plan de mejoras de EduApuntes

Basado en la revisión de proyectos similares en GitHub (dic 2026): sherpa-onnx, whisper.cpp, My Lecto, LectureVault, VoiceRecorder, WhisperStudio, Harkenizer, Meetily, entre otros.

## ✅ Hecho (v1.7)
- Gemini con modelos fijos: `gemini-3.5-flash-lite` para organizar y `gemini-3.5-transcribe` para transcribir. Se dejó de usar `gemini-flash-latest`, que piensa demasiado y tiene poca cuota gratis.
- Audio comprimido a AAC/M4A de 32 kbps antes de subir: unas 8 veces menos datos.
- Subida con la Files API y partes de 28 min (2 a 4 peticiones por clase en lugar de 18).
- Diarización: la transcripción marca `[Hablante A]`, `[Hablante B]` para separar al profesor de los alumnos.
- Timeouts de 10 min y reintentos que respetan `retryDelay`.
- Diagnóstico de conexión dentro de la app.

## Siguiente: entrega 2 (estudio)
- [x] Tarjetas de repaso con sistema Leitner (v5).
- [ ] Pasar las tarjetas a **FSRS-6** y exportarlas a **AnkiDroid**.
- [ ] **Mapa conceptual** con Mermaid (`mindmap`) renderizado sin internet en un WebView con mermaid.js en assets.
- [ ] **Conexiones entre materias** (mismo autor o concepto en varias materias).
- [ ] **Foto del pizarrón** con OCR (ML Kit text-recognition, funciona sin servicios de Google).

## Confiabilidad
- [x] Recuperar la grabación si la app se cierra: encabezado WAV cada 5 s y reparación al abrir (v5).
- [x] Comprimir a AAC y borrar el WAV cuando la clase ya tiene apuntes (opcional, v5).
- [x] La transcripción en la nube guarda cada tramo y continúa donde se quedó (v5).
- [x] IAs de respaldo en cascada (v1.9): principal → Gemini → Mistral → Cloudflare → Groq → OVHcloud sin registro. Las que llegan a su límite descansan 20 min.
- [ ] Guardar las claves cifradas con Android Keystore (patrón de LectureVault).

## Sin internet (más grande)
- [ ] Cambiar Vosk por **sherpa-onnx** con Silero VAD y un modelo español (Fast-Conformer CTC o Moonshine base-es) para el texto en vivo.
  - Primero: instalar el APK de demo de sherpa-onnx en la MatePad y medir latencia y temperatura.
- [x] Transcripción final 100 % en la tablet con **whisper.cpp** v1.9.6 (C++ por JNI): modelos tiny/base/small en q5, cortes en silencios, prueba de velocidad (v4).
- [ ] Compilar una segunda versión de ggml para procesadores con ARMv8.2 (fp16/dotprod) y elegirla al abrir la app: más velocidad en tablets nuevas.
- [ ] Probar **Parakeet TDT 0.6B v3** (whisper.cpp ya lo soporta desde 1.9) y comparar con Whisper small en español.

## Entrega 3
- [ ] Reporte de lectura desde un PDF de la lectura (además de la clase).
- [ ] Portada con los logos de la UPN y de la licenciatura (imágenes que elija el usuario).
- [ ] Lecturas en PDF por materia, con preguntas sobre ellas.
- [ ] Respaldo de apuntes en Markdown a un repo de GitHub, o exportación a Obsidian por SAF.
