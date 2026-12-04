# fur

Furnace (`.fur`) modules, ported from [furnace](https://github.com/tildearrow/furnace) dev260 (GPL-2.0)
into `mdplayer.lib.fur`.

* a module is not emulated directly: the ported engine (`DivEngine`) runs furnace's dispatches
  (`lib/fur/platform/Platform*.java`, registered in `Platforms`) in register-dump mode, and the port of
  furnace's own VGM export (`VgmExport`) writes a VGM, which `FurPlugin` (a `VGMPlugin`) plays
* so only systems with a VGM form can play; the others are logged as "systems not played"
  (furnace's `vgmVersion` in `SysDefs`, plus `VgmExport.EXTENDED`)
* systems VGM has no form for, but which have an emulator in mdplayer or its libraries, go out in
  mdplayer's own VGM extension, see below
* `VgmExport` also records a per-tick timeline of notes, volumes and instruments; `fmdsp/FurReader` shows
  furnace's channels from it (`DriverChannelsSource`), and hides the chip readers so a channel is not
  shown twice
* files older than version 239 keep their legacy sample mode as read; it is not converted

## systems

played (48), each checked against a furnace render, see below

| family   | systems                                                                         |
|----------|---------------------------------------------------------------------------------|
| FM       | YM2151, OPZ (YM2414), YM2203, YM2608, YM2610, YM2610B, YM2612, YM2413, VRC7, OPL, OPL2, OPL3, Y8950, OPL4 |
| PSG      | SN76489, T6W28, AY-3-8910, AY8930, SAA1099, POKEY                               |
| PSG (ext) | SID 6581, SID 8580, MSM5232                                                    |
| wave     | Game Boy, PC Engine, NES, FDS, SCC, SCC+, WonderSwan, Virtual Boy               |
| wave (ext) | VRC6, N163, MMC5, Bubble System (K005289)                                     |
| PCM      | SegaPCM, RF5C68, MSM6258, MSM6295, GA20, K053260, X1-010, C140, C219, YMZ280B, MultiPCM, QSound |
| PCM (ext) | SNES (S-DSP)                                                                   |

(ext): not in the VGM spec, see "VGM extension"


ported, not played

* ES5506: furnace disables its VGM ("removed from VGM due to faulty implementation"), libvgm's `es5506.c`
  is an empty stub and mdsound has only the ES5505; the port is unvalidated

not played (no VGM form, no emulator here): Amiga, Lynx, TIA, SID2, SID3, GBA, NDS, PET, VIC-20, TED,
PV-1000, Dave, ESFM, PCM DAC, K007232, Namco WSG/C15/C30, µPD1771C, PC Speaker, Pokémon Mini, Pong,
PowerNoise, SM8521, Supervision, VERA, YMU759, ZX beeper, Sound Unit, Bifurcator, 5E01, Dummy

## VGM extension

the systems VGM has no form for are written as mdplayer's own extension (`lib/vgm/VgmExt`), which only
mdplayer reads; other players skip the unknown command and data block and play the rest

* header: the extra header grows to 16 bytes, its third word points to a chip list placed after the
  volume table: `u8 count`, then per chip `u8 type, u32 clock` (bit 30: a second chip)
* write: `E2 tt aa aa dd`, type `tt` (bit 7: second chip), a 16-bit big-endian address, the data
* ram: data block type `0xDF`, `u8 type, u32 start, data`
* types: 1 VRC6, 2 N163, 3 MMC5, 4 SID 6581, 5 SID 8580, 6 SNES

addresses are the chip's own: the cartridge's for VRC6 (0x9000..), N163 (0x4800/0xf800) and MMC5
(0x5000..), the SID's 0..0x18. the SNES writes `(delay << 8) | register`: furnace lets one DSP write
through per DSP sample and holds a key off a few samples before the key on after it, and
`SpcSoundInst` replays that queue the same way; the sample directory, wavetables and BRR samples are its
64 KiB of ram, the whole image sent once at the start, then only the bytes that change

the emulators: nsfplay's VRC6, N163 and MMC5 from mdsound (`NpSoundInst`), reSID from the SID driver
(`SidSoundInst`), libgme's `SpcDsp` from vavi-sound-emu (`SpcSoundInst`)

two systems use drafts libvgm already reads instead: Bubble System as a K005289 (header 0xEC, command
`0x42`, the waves as prom block `0xC3`), MSM5232 (header 0xF4, command `0x43`); the local libvgm build
has neither, so both are checked through mdplayer only

## validation

samples: [furnace-chipruns](https://github.com/allthemalware/furnace-chipruns), a 20.5 s chromatic run
per system, with furnace's own WAV renders as the reference

* export each sample to VGM, render it with libvgm `vgm2wav`, and compare it with furnace's WAV:
  envelope correlation, rms, and the autocorrelation pitch of every 50 ms window
* all 40 match in pitch, the envelope correlation is 0.96 .. 1.0 (AY8930 rendered by mdplayer, see below)
* the 8 extension systems are rendered by mdplayer (`VgmWavRender`), mdplayer lagging furnace 0.5 s:
  MMC5 259/259 windows in pitch, envelope 0.99; VRC6 253/253, 0.60 (the attack transients differ, the
  notes line up); N163 follows the run (furnace's own render shows subharmonics of its channel
  multiplexing), 0.999; Bubble System 0.9994; MSM5232 within 1%; SID 6581 37/37 and 8580 39/39 notes;
  SNES 259/259, 0.9996
* `FurDriverTest#play` plays each through mdplayer itself: sound, fmdsp channels and key-ons
  (`-Dfur.files=a.fur,b.fur`)

## levels

`DefaultVolumeBalance_FUR.xml` is calibrated against furnace's own mix, not to equal loudness: each chip
is levelled to furnace's render of its chip run (`VolumeBalanceCalibrator --reference-dir`), so a song
of several chips keeps the balance its composer heard. Furnace's chips span 26 dB (OPL4 -36.7 dBFS ..
MSM6258 -10.0), and MultiPCM ends at -42, K053260 -31, WonderSwan -32 and the OPNA/OPNB at -30

```
java ... mdplayer.tool.VolumeBalanceCalibrator --only FUR --target-dbfs -21.8 --seconds 8 \
    --reference-dir <furnace wavs> --files <the 48 chip runs, pathSep separated>
```

* the Bubble System's K005289 needs more than the balance's +20 ceiling and stops there, quieter than
  furnace

* 35 of the 40 land within 0.5 dB of furnace's balance; OPZ (the OPM's class), the AYs, OPLL and POKEY are
  up to 3 dB under, as two runs share one chip class or rests weigh differently
* the NES family is not levelled: its run plays three chip classes (APU, DMC, FDS), so it has no
  one-chip reference, and mdplayer's NES output sits on a DC offset of ~1900 with a ~±600 swing, which
  is most of what the calibrator measures

## differences from furnace

* OPZ goes out as an OPM, as furnace does, but its OPZ-only registers are dropped (`VgmExport.isOpzOnly`):
  they share OPM addresses and choose by a bit of the data, so an OPM takes them as its own and a
  `40 80` (waveform 0) sets MUL 0, an octave down. furnace's own export writes them
* MultiPCM: furnace's register dump is broken (its guard `a<7 && a>9` never passes, and it takes the slot
  of a channel number shifted again), so its own VGMs carry only slot selects; the port writes what the
  code means: the channel's slot, then address and data, skipping the OPL4-only registers 7..9
* ES5506 reads the control register back from its emulator each tick; the port keeps the value written
* AY8930 (VGM AY type 0x03) plays on mdsound's `Ay8930`, a port of the MAME core furnace carries with
  its expanded mode; libvgm has no expanded mode, so it is checked against furnace's WAV only
  (pitch 259/259, envelope 0.985). Its tables are moved to make silence 0, as furnace's output is
* effects that live in furnace's `acquire()` (AY DAC, timer FX, ...) are not in a VGM, in furnace either;
  so the VRC6 pulses' and MMC5's PCM modes and the SID's PCM channel stay silent
* SID: reSID loses a gate write that lands on the cycle its ADSR counter steps (the hardware's delay
  bug), and the note starts one counter wrap (~30 ms) late. furnace writes on other cycles and never hits
  it; `SidSoundInst` clocks one cycle first when the step is pending (`Sid.envelopeStepPending`)
