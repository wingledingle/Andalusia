# On-device models (all Apache-2.0, from Google MediaPipe)

| File | Model | Used for |
|---|---|---|
| `classifier.tflite` | EfficientNet-Lite image classifier | Broad category (animals, vehicles, buildings…) |
| `embedder.tflite` | MobileNet-V3 image embedder | "Find similar", duplicates, learning from your corrections |
| `face_landmarker.task` | Face Landmarker | Faces, and cutting out eyes, noses, mouths and ears |
| `hand_landmarker.task` | Hand Landmarker | Hands category, and cutting hands out of larger images |
| `pose_landmarker.task` | Pose Landmarker (lite) | Poses category (full figures) |
| `hair_segmenter.tflite` | Hair Segmentation | Hair category |

Sources: https://ai.google.dev/edge/mediapipe/solutions/vision (model cards list the Apache-2.0 licence).
Before a gallery post is uploaded, the classifier and face/pose models also run a quick safety check (`Analyzer.screen`): swimwear/underwear labels and a skin-tone share. The findings go to moderators as hints; they never block a post on their own.
Patterns are detected without a model (autocorrelation periodicity, `Analyzer.patternScore`).
Everything runs on the device; no image leaves the phone.
