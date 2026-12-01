# fmp

## Usage

```
-Dmdplayer.fmp.driver=2    # FmpDriver2: 98fmplayer's FMP driver ported to java (lib/fmp/fmplayer98),
                           #   needs no FMP.COM; fmdsp rows come from the driver's own track status
                           # unset or 1: FmpDriver, FMP.COM on the nise98 PC-98 emulator, as before
-Dmdplayer.fmp.dir=...     # where FMP.COM (driver 1) and FMC.EXE (MML compile, either driver) are
-Dmdplayer.fmp.pvi=...     # ';' separated directories searched for .PVI/.PZI after the song's own
```

MML (`.MPI` `.MVI` `.MZI`) is still compiled by FMC.EXE on nise98 whichever driver plays it.

### FmpDriver2 vs FMP.COM

Checked by logging the OPNA writes tick by tick (`FmpRegisterDiff`) over 92 songs x 4000 ticks:

- the java port leaves the chip in the same state as the original C 98fmplayer (built from source as a
  reference) on every tick of every song, once its `read16le`, which kept 8 of the 16 bits, was fixed
- against FMP.COM, 42 songs are identical; the rest differ where 98fmplayer's reverse engineering does:
  the hardware LFO with a delay (`022`), FM TL in 3 songs, SSG envelope steps one tick apart.
  Rendered, the songs tried (ADPCM, PPZ8, PDZF) are within 1 dB of FMP.COM second by second.
- one deliberate departure from the C: FM 1-6 start panned to the centre as FMP.COM has them; 98fmplayer
  left them at 0, so a song switching the hardware LFO off before panning (FH_MSX00's FM2) was silent

| name | type | status | desxription                  |
|------|------|:------:|------------------------------|
| MPI  | MML  |        | for OPN                      |
| MVI  | MML  |        | for OPNA                     |
| MZI  | MML  |        | for OPN or OPNA w/ PPZ8      |
| OPI  | SEQ  |   ✅️   | for OPN                      |
| OVI  | SEQ  |   ✅️   | for OPNA                     |
| OZI  | SEQ  |   ✅️   | for OPN or OPNA w/ PPZ8      |
| PVI  | PCM  |   ✅️   | ADPCM for FMP, PMDPPZ, PMDB2 |

- PPZ ... SSGPCM PCM 3ch
- PPZ8 ... driving by 86/WSS = OZI (✅️ plugin)
- PDZF, Z8X ... remaining PPZ8 channels XYZ driving by FM3Extend part
- .OWI, .PWI ... [FMP7](http://guu.fmp.jp/archives/493)

## References

 - https://www.aosoft.jp/pdzfz8x/
 - https://github.com/yuuqilin/RetroJapSound
 - https://github.com/myon98/98fmplayer/blob/master/fmdriver/fmdriver_fmp.c (c, reverse engineered)

## TODO

 - ~~fmp7~~
   - ~~dosbox?~~ 
