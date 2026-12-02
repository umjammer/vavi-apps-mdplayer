# organya

Organya (`.org`, Pixel's Org Maker, Cave Story), ported from
[organism](https://gitdab.com/LunarLambda/organism) 0.5.0 (rust, MPL-2.0) into `mdplayer.lib.organya`.

* the file is recognized by its magic `Org-01`..`Org-03`, not by the extension
* no chip: the driver renders through organism's DirectSound-like mixer (6 tap lanczos), like hvl/sid
* the instruments are organism's `Samples.bnk` (Org Maker's WAVE100 + 12 drums), bundled as a resource
* an org carries no title, the playlist shows the file name
* fmdsp: `OrganyaReader`, the 8 wave tracks on the FM rows, the 8 drum tracks on the PCM rows

## validation

`OrganyaEngineTest#renderWav` renders what `organism <file> 0 wav` does (intro + one loop at 44.1 kHz).
Against organism itself: same length, 99.98% of samples identical, the rest off by 1 LSB (java `sin` vs rust `f32::sin`).

## limits (same as organism)

* Org-03 drums past the bank's 12 are silent
* Cave Story's own PixTone percussion is not emulated, the Org Maker wave drums are used
* jingles (Gameover, Got Item!, ...) still loop, the format has no end mark
* the mixer saturates like organism does, so loud songs (Gravity, Eyes of Flame) clip at full scale
