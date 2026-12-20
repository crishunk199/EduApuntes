# Plan de mejoras de EduApuntes

Basado en la revisión de proyectos similares en GitHub (dic 2026): sherpa-onnx, whisper.cpp, My Lecto, LectureVault, VoiceRecorder, WhisperStudio, Harkenizer, Meetily, entre otros.

## ✅ Hecho (v1.7)
- Gemini con modelos fijos: `gemini-3.5-flash-lite` para organizar y `gemini-3.5-transcribe` para transcribir. Se dejó de usar `gemini-flash-latest`, que piensa demasiado y tiene poca cuota gratis.
- Audio comprimido a AAC/M4A de 32 kbps antes de subir: unas 8 veces menos datos.
- Subida con la Files API y partes de 28 min (2 a 4 peticiones por clase en lugar de 18).
- Diarización: la transcripción marca `[Hablante A]`, `[Hablante B]` para separar al profesor de los alumnos.
- Timeouts de 10 min y reintentos que respetan `retryDelay`.
- Diagnóstico de conexión dentro de la app.

## ✅ Hecho (dic 2026, segunda entrega)
- Respaldo y restauración en .zip (con o sin audios) y compresión del WAV a .m4a cuando la clase ya está transcrita.
- «Pregúntale a tus apuntes» (BM25 sobre apuntes, transcripción por minuto, notas y lecturas; la IA cita la fuente).
- Modo examen con calificación de preguntas abiertas e historial.
- Tarjetas con **FSRS-5** (implementación propia, parámetros por defecto) y exportación a Anki en texto separado por tabuladores.
- Lecturas en PDF (pdfbox-android) con resumen y relación con las clases.
- Borradores de trabajos UPN: planeación, ensayo, reporte de lectura y cuadro comparativo.
- Recordatorios de entregas, aviso antes de clase, widget «Grabar» y notas escritas por clase.
- Versión unificada con los Releases (versionName = 1.N) y pruebas unitarias en CI.

## Siguiente: entrega 2 (estudio)
- [ ] Exportación directa a **AnkiDroid** con su API (`addNotes()` en lote) en lugar del archivo de texto.
- [ ] **Mapa conceptual** con Mermaid (`mindmap`) renderizado sin internet en un WebView con mermaid.js en assets.
- [ ] **Conexiones entre materias** (mismo autor o concepto en varias materias).
- [ ] **Foto del pizarrón** con OCR (ML Kit text-recognition, funciona sin servicios de Google).

## Confiabilidad
- [ ] Grabar en trozos y recuperar la grabación si la app se cierra (patrón de My Lecto).
- [x] Borrar el WAV al terminar de procesar y dejar AAC/M4A (≈14 MB/h en lugar de 115 MB/h).
- [ ] Firmar el APK con una llave fija (secreto de GitHub) para que las actualizaciones se instalen encima sin desinstalar.
- [ ] Cadena de WorkManager por etapas que guarde cada resultado: comprimir → subir → transcribir → apuntes (patrón de VoiceRecorder).
- [x] IAs de respaldo en cascada (v1.9): principal → Gemini → Mistral → Cloudflare → Groq → OVHcloud sin registro. Las que llegan a su límite descansan 20 min.
- [ ] Guardar las claves cifradas con Android Keystore (patrón de LectureVault).

## Sin internet (más grande)
- [ ] Cambiar Vosk por **sherpa-onnx** con Silero VAD y un modelo español (Fast-Conformer CTC o Moonshine base-es) para el texto en vivo.
  - Primero: instalar el APK de demo de sherpa-onnx en la MatePad y medir latencia y temperatura.
- [ ] Transcripción final 100 % en la tablet con **Parakeet TDT 0.6B v3** (int8 solo-MatMul), de noche y con la tablet cargando.

## Entrega 3
- [ ] Respaldo de apuntes en Markdown a un repo de GitHub, o exportación a Obsidian por SAF.
