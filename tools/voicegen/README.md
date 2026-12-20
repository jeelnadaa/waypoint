# voicegen

Generates Waypoint's character voice packs (SPEC.md §6). Runs on the owner's PC; the app only plays the result.

```
cd tools/voicegen
python -m venv .venv && .venv\Scripts\activate          # Windows
pip install -r requirements.txt kokoro faster-whisper   # + torch (CPU wheel is enough for Kokoro)
python -m voicegen script outlaw                         # print every expanded line
python -m voicegen build outlaw --model kokoro --takes 2 # writes app/src/main/assets/voices/outlaw
python -m pytest tests                                   # pipeline tests (no model needed)
```

How a pack is made:
1. `characters/<id>/character.yaml` is the character: personality, model voice per adapter, effects, and every line as
   templates. `{Dist}`/`{dist}` become spoken distances, `{lex:key}` becomes the world's own word (theme lexicon).
2. Every event × distance bucket × variant is expanded (about 350 lines per character, metric and imperial).
3. Each line is synthesised several times; each take is trimmed, loudness-normalised (-16 LUFS) and checked:
   length, clipping and (with faster-whisper) that it says exactly the scripted words. The best take wins.
4. The theme effect chain is applied and the clip is encoded as Opus; `voice.json` and `SOURCE.md` are written.

Rules: voices are original. Use a model's built-in speakers or designed voices; never clone a real person
(voice actors included) and never use downloaded "character voice" models. Record each model's license in the
character file. Models are compared by a blind listening bake-off (SPEC.md §6.4); add a model by adding an adapter.
