# fur

Furnace (`.fur`) modules, ported from [furnace](https://github.com/tildearrow/furnace) dev260 (GPL-2.0)
into `mdplayer.lib.fur`.

* a module is not emulated directly: the ported engine (`DivEngine`) runs furnace's dispatches
  (`lib/fur/platform/Platform*.java`, registered in `Platforms`) in register-dump mode, and the port of
  furnace's own VGM export (`VgmExport`) writes a VGM, which `FurPlugin` (a `VGMPlugin`) plays
* so only systems furnace can write to a VGM can play; the others are logged as "systems not played"
  (furnace's `vgmVersion` in `SysDefs`)
* `VgmExport` also records a per-tick timeline of notes, volumes and instruments; `fmdsp/FurReader` shows
  furnace's channels from it (`DriverChannelsSource`), and hides the chip readers so a channel is not
  shown twice
* files older than version 239 keep their legacy sample mode as read; it is not converted

## systems

played (39), each checked against a furnace render, see below

| family   | systems                                                                         |
|----------|---------------------------------------------------------------------------------|
| FM       | YM2151, OPZ (YM2414), YM2203, YM2608, YM2610, YM2610B, YM2612, YM2413, VRC7, OPL, OPL2, OPL3, Y8950, OPL4 |
| PSG      | SN76489, T6W28, AY-3-8910, SAA1099, POKEY                                       |
| wave     | Game Boy, PC Engine, NES, FDS, SCC, SCC+, WonderSwan                            |
| PCM      | SegaPCM, RF5C68, MSM6258, MSM6295, GA20, K053260, X1-010, C140, C219, YMZ280B, MultiPCM, QSound |

ported, not played

* Virtual Boy: the VGM is right (libvgm plays it), mdsound has no VSU core and `lib/vgm/Vgm` skips `0xc7`
* AY8930: the expanded mode is in neither mdsound nor libvgm, the chip run is near silent
* ES5506: furnace disables its VGM ("removed from VGM due to faulty implementation"), libvgm's `es5506.c`
  is an empty stub and mdsound has only the ES5505; the port is unvalidated

not played (no VGM form): Amiga, Lynx, TIA, SID (6581, 8580, SID2, SID3), SNES, N163, VRC6, MMC5,
GBA, NDS, PET, VIC-20, TED, PV-1000, Dave, ESFM, PCM DAC, K007232, Bubble System, Namco WSG/C15/C30,
MSM5232, µPD1771C, PC Speaker, Pokémon Mini, Pong, PowerNoise, SM8521, Supervision, VERA, YMU759,
ZX beeper, Sound Unit, Bifurcator, 5E01, Dummy

## validation

samples: [furnace-chipruns](https://github.com/allthemalware/furnace-chipruns), a 20.5 s chromatic run
per system, with furnace's own WAV renders as the reference

* export each sample to VGM, render it with libvgm `vgm2wav`, and compare it with furnace's WAV:
  envelope correlation, rms, and the autocorrelation pitch of every 50 ms window
* all 39 match in pitch, the envelope correlation is 0.96 .. 1.0
* `FurDriverTest#play` plays each through mdplayer itself: sound, fmdsp channels and key-ons
  (`-Dfur.files=a.fur,b.fur`)

## levels

libvgm's chip volumes are not furnace's mix; envelopes match, these levels do not

| system   | vs furnace | why                                    |
|----------|-----------:|----------------------------------------|
| MultiPCM |    -17 dB  | chip volume in the VGM mix             |
| K053260  |    -10 dB  | furnace scales its core differently    |
| YMZ280B  |    -10 dB  | furnace's post amp of 4                |
| SegaPCM, GA20, RF5C68, POKEY, VB | -4 .. -12 dB | VGM chip volumes |

there is no FUR volume calibration yet (`DefaultVolumeBalance_FUR.xml` is the VGM one)

## differences from furnace

* OPZ goes out as an OPM, as furnace does, but its OPZ-only registers are dropped (`VgmExport.isOpzOnly`):
  they share OPM addresses and choose by a bit of the data, so an OPM takes them as its own and a
  `40 80` (waveform 0) sets MUL 0, an octave down. furnace's own export writes them
* MultiPCM: furnace's register dump is broken (its guard `a<7 && a>9` never passes, and it takes the slot
  of a channel number shifted again), so its own VGMs carry only slot selects; the port writes what the
  code means: the channel's slot, then address and data, skipping the OPL4-only registers 7..9
* ES5506 reads the control register back from its emulator each tick; the port keeps the value written
* effects that live in furnace's `acquire()` (AY DAC, timer FX, ...) are not in a VGM, in furnace either
