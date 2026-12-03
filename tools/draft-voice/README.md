# Draft night voice

The commentator heard on draft night (SPEC 8.5) is a set of short recorded
clips in `app/src/main/assets/draft_voice/`, one per line, that the app plays
one after another: "With the seventh pick in the draft," / "the Boston
Colonials select" / "a wide receiver." / then the analyst's verdict and
reasons.

- `clips.json` - every clip and the words it says, as
  `DraftCommentary.voiceClips` gives them for the clubs in `teams.json`.
  `DraftVoiceClipsTest` fails when it and the game disagree, or when a clip
  is missing, so a changed line in `narrative/draft.json` is caught.
- `batches.json` - the voice and model, and the takes the clips were recorded
  in: each take reads several lines, with a delivery tag such as `[excited]`
  or `[skeptical]` and a `[long pause]` between them.
- `split.py` - cuts a take into its clips at the pauses and writes them as
  mono Ogg Vorbis, loudness-matched.

## Recording a line again

1. Change the line in `engine/src/main/resources/narrative/draft.json`.
2. Update `clips.json` and that batch's `prompt` in `batches.json`.
3. Generate the batch's prompt with the ElevenLabs voice and model named in
   `batches.json`, and download the take as mp3.
4. `python3 tools/draft-voice/split.py <batch> <take.mp3>`. It stops if it
   cannot tell the breaks between lines from the pauses inside them; listen,
   and pass `--accept` once the longest pauses are the right ones.
5. `./gradlew :app:testDebugUnitTest --tests '*DraftVoiceClipsTest'`.

Record on a paid ElevenLabs plan: free-plan audio is not licensed for
commercial use (docs/AUDIO-CREDITS.md).
