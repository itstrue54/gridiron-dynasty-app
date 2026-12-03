# Crowd sound credits

The crowd in `app/src/main/res/raw/crowd_*.ogg` is cut, mixed to mono and
level-matched from these recordings. Originals are not kept in the repository.

| Clip | Recording | Author | Licence |
|---|---|---|---|
| crowd_roar_1, crowd_cheer_1, crowd_cheer_2, crowd_win, crowd_bed | [Free Crowd Cheering Sounds](https://opengameart.org/content/free-crowd-cheering-sounds) (tracks 03-06, 10) | Gregor Quendel | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) - credit required, given in the app's About screen |
| crowd_roar_2 | [Crowd and field noise before and during homerun hit at MLB baseball stadium](https://freesound.org/s/691975/) | bmadore | CC0 |
| crowd_boo_1 | [CRWDAngr_Booing, Angry (GSC24, XY)](https://freesound.org/s/763807/) | ShangusBurger (Shane Vincent, GameSoundCon 2024 walla session) | CC0 |
| crowd_boo_2, crowd_loss | [Crowd, large outrage then booing reaction, hockey game, 2011](https://freesound.org/s/577098/) | TRP | CC0 |
| crowd_groan | [CRWDReac_Excitement Build Up, Let Down (GSC24, XY)](https://freesound.org/s/763884/) | ShangusBurger | CC0 |
| crowd_gasp | [CRWDReac_Crowd Gasping In Surprise 02 (GSC24, XY)](https://freesound.org/s/763876/) | ShangusBurger | CC0 |
| crowd_murmur | [Stadium Crowd](https://freesound.org/s/274516/) | stomachache | CC0 |

Changes made: trimmed, faded in and out, mixed to mono 22.05 kHz, gain set by
loudness (EBU R128), encoded as Ogg Vorbis; the bed's tail is crossfaded into
its head to loop.

# Draft night voice

The commentator in `app/src/main/assets/draft_voice/*.ogg` (SPEC 8.5) is
synthetic speech generated with [ElevenLabs](https://elevenlabs.io): the voice
"Jacob L. - Energetic Radio & Promo" from the ElevenLabs voice library, model
eleven_v4, recorded on 2026-12-03 on a paid (Starter) ElevenLabs plan, which
grants a commercial licence to the audio. `tools/draft-voice/` has every line
(`clips.json`), the takes it was recorded in with their delivery tags
(`batches.json`) and the script that cut the takes into clips (`split.py`).
The original takes are not kept in the repository.

Licence: ElevenLabs' terms for paid plans - commercial use allowed. The
clips must be re-recorded on a paid plan too if a line changes; audio made
on the free plan is not licensed for commercial use. The app's About screen
credits ElevenLabs anyway.

Changes made: each take cut at its pauses into one clip per line, gain set
by loudness (EBU R128), mixed to mono 24 kHz, encoded as Ogg Vorbis.
