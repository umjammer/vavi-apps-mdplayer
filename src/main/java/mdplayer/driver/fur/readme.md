# fur

Furnace (`.fur`) modules, ported from [furnace](https://github.com/tildearrow/furnace) dev260 (GPL-2.0)
into `mdplayer.lib.fur`.

* the ported engine (`DivEngine`) runs furnace's dispatches (`lib/fur/platform/Platform*.java`,
  registered in `Platforms`) in register-dump mode, and the port of furnace's own VGM export
  (`VgmExport`) writes a VGM, which `FurPlugin` (a `VGMPlugin`) plays
* a system VGM has no form for, but which mdplayer or its libraries can emulate, goes out in mdplayer's
  own VGM extension, see below
* a system with an emulator of its own (the dispatch's `acquire()`) plays direct: `DirectRenderer`
  re-runs the engine in step with the VGM (a tick marker in the VGM each tick) and `FurDirectSoundInst`
  plays its output, resampled by a port of furnace's blip_buf (`Blip`) as furnace's dispatch container
  does. so do some that VGM could carry, where the VGM player's core is not furnace's
  (`DivDispatch.preferDirect`): GB, NES, SNES, the TI chip types of the SMS system and AY8910
* past VGM's two chips of a kind, a system without `acquire()` plays on an mdsound core of its own fed
  its register dump (`ChipBridge`)
* `VgmExport` also records a per-tick timeline of notes, volumes and instruments; `fmdsp/FurReader` shows
  furnace's channels from it (`DriverChannelsSource`), and hides the chip readers so a channel is not
  shown twice
* files older than version 239 keep their legacy sample mode as read; it is not converted

## systems

every system furnace plays, checked against furnace's own render or its own VGM, see below. Dummy
(silent in furnace too) is the only one without sound

| family   | systems                                                                         |
|----------|---------------------------------------------------------------------------------|
| FM       | YM2151, OPZ (YM2414), YM2203, YM2608, YM2610, YM2610B, YM2612, YM2413, VRC7, OPL, OPL2, OPL3, Y8950, OPL4, YMU759 (as furnace's OPL3) |
| FM (ch 3) | the extended channel 3 and CSM of YM2612 (also DualPCM), YM2203, YM2608, YM2610, YM2610B |
| FM (ext) | ESFM (ESS ES1xxx)                                                              |
| PSG      | SN76489, T6W28, AY8930, SAA1099, POKEY                                          |
| PSG (ext) | SID 6581, SID 8580, MSM5232, VERA (Commander X16, PSG and PCM)               |
| wave     | PC Engine, FDS, SCC, SCC+, WonderSwan, Virtual Boy                              |
| wave (ext) | VRC6, N163, MMC5, Bubble System (K005289), Sound Unit (tildearrow)          |
| PCM      | SegaPCM, RF5C68, MSM6258, MSM6295, GA20, K053260, X1-010, C140, C219, YMZ280B, MultiPCM, QSound |
| PCM (ext) | Amiga (Paula)                                                                 |
| direct   | Game Boy (SameBoy), NES (puNES), 5E01 (nsfplay's), SNES (blargg's SPC_DSP), SMS TI chip types and AY-3-8910/YM2149/5B/8914 (furnace's MAME cores, with the AY's PSG DAC and timer effects), SID2, SID3, Klattsch, ES5506, NDS, GBA DMA/MinMod, Lynx, TIA, PET, VIC-20, TED, PV-1000, Dave, PCM DAC, K007232, Namco WSG/C15/C30, PC Speaker, Pokémon Mini, PowerNoise, SM8521, Supervision, ZX beeper (both), Bifurcator, Pong, µPD1771C (MAME's HLE, as furnace's SCV) |

(ext): not in the VGM spec, see "VGM extension"

## VGM extension

the systems VGM has no form for are written as mdplayer's own extension (`lib/vgm/VgmExt`), which only
mdplayer reads; other players skip the unknown command and data block and play the rest

* header: the extra header grows to 16 bytes, its third word points to a chip list placed after the
  volume table: `u8 count`, then per chip `u8 type, u32 clock` (bit 30: a second chip)
* write: `E2 tt aa aa dd`, type `tt` (bit 7: second chip), a 16-bit big-endian address, the data
* ram: data block type `0xDF`, `u8 type, u32 start, data`
* types: 1 VRC6, 2 N163, 3 MMC5, 4 SID 6581, 5 SID 8580, 6 SNES, 7 Amiga, 8 ESFM, 9 VERA, 10 Sound Unit

addresses are the chip's own: the cartridge's for VRC6 (0x9000..), N163 (0x4800/0xf800) and MMC5
(0x5000..), the SID's 0..0x18. the SNES writes `(delay << 8) | register`: furnace lets one DSP write
through per DSP sample and holds a key off a few samples before the key on after it, and
`SpcSoundInst` replays that queue the same way; the sample directory, wavetables and BRR samples are its
64 KiB of ram, the whole image sent once at the start, then only the bytes that change

the Amiga writes the custom registers (`$DFF000 + reg`); their values are 16 bit, so each goes as two
writes, the high byte to the odd address, then the low byte to the even one, which writes the
register. chip ram (waves, the silent word at $400, the samples) goes as data blocks. furnace's own
Paula takes a sample's start when DMA goes on, and its dispatch writes the loop's location right
after; a real Paula loads its pointer from AUDxLC only at the channel's first DMA slot, a line later,
and would start at the loop. so the loop goes to pseudo registers ($310 + x * 16), and
`PaulaSoundInst` writes them to AUDxLC/AUDxLEN when Paula has loaded the pointer, as a replayer does
from the audio interrupt. it also replays furnace's write queue: one write a colour clock, and
6144 colour clocks of nothing after DMA goes off. pseudo registers $300/$302/$304 carry the LED filter,
the model and the stereo separation, and the output is furnace's: its stereo mix and two-pole filter

ESFM writes its native mode registers (0x000..0x7ff: 32 a channel, 8 an operator, the key ons from
0x240); the pseudo register 0x800 picks the revision (0 clips, 1 overflows as the ES1869 and later).
furnace feeds the chip one write a sample and makes its hard reset wait with dummy writes to 0x25f,
so those stay in the VGM and `EsfmSoundInst` replays the queue the same way

VERA writes its registers (0x00..0x3f the PSG, 0x40 AUDIO_CTRL, 0x41 AUDIO_RATE). furnace keeps the PCM
FIFO topped up itself from `acquire()` (dumping, it writes each whole sample at once, for a ZSM), so the
samples go as one data block and a note says which to feed with pseudo registers: 0x100 the chip type,
0x101 the feed's pan, 0x104.. the position (3 bytes), 0x108.. the sample's address, frames, loop start
and loop end (4 × 32 bit), 0x118 start (bit 0 16 bit, bit 1 loop) or stop (bit 7). `VeraSoundInst`
feeds the FIFO from them as `acquire()` does

the Sound Unit writes its 256 register bytes (32 a channel, the C struct's layout; the chip itself moves
some of them: the sweeps, the PCM position, the mix into IL1/IL2). its sample memory (8 or 64 KiB, the
echo buffer at its top) goes as a data block; the pseudo register 0x100 sets the size (bit 0) and the
PDM output (bit 1) and resets the chip. it runs at clock / 4 (309 kHz), so `SoundUnitSoundInst`
averages the chip samples that fall in each output sample

the emulators: nsfplay's VRC6, N163 and MMC5 from mdsound (`NpSoundInst`), reSID from the SID driver
(`SidSoundInst`), libgme's `SpcDsp` from vavi-sound-emu (`SpcSoundInst`; .fur's SNES plays direct now, on the port of furnace's own SPC_DSP, the type stays readable), ESFMu (`lib/esfm`, `EsfmSoundInst`, LGPL-2.1-or-later, ported
in its native mode only: furnace never leaves it), the x16 emulator's `vera_psg.c`/`vera_pcm.c` (`lib/vera`,
`VeraSoundInst`, BSD-2-Clause), furnace's own `su.cpp` (`lib/su`, `SoundUnitSoundInst`, MIT), and Paula from
[AmiJa](https://github.com/zolfrik/amija-amiga-emulator) (`lib/amiga`, `PaulaSoundInst`). AmiJa is not
on maven, so its `Paula` (the audio channels' state machine unchanged, the disk, UART, pots and CPU
interrupts cut) and `BlepMixer` are copied in, GPL-3.0-or-later; `AmigaAudio` stands in for Agnus:
the DMAL loads at CCK 0, the audio slots at CCK 13, 15, 17, 19 of a 227 CCK line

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
  SNES 259/259, 0.9996; Amiga 259/262 (the 3 are note onsets), 0.9973. Amiga's wavetable mode is
  not checked: the chip run plays a sample
* the extended channel 3 and CSM modes (`OPNExt`, the five ext dispatches of furnace being one file
  five times) are checked against furnace's own `-vgmout`: 9 demos, YM2612 EXT/CSM/DualPCM EXT, YM2203
  EXT, YM2608 EXT, YM2610 EXT, YM2610B EXT, write the same registers at the same samples up to the
  end of the song (furnace's file then goes on past the loop). The YM2203's and YM2608's `rate`, in
  which a hard reset's wait is counted, is ymfm's at furnace's default core (clock / 24, clock / 48);
  it was 3 times slower before
* ESFM has no VGM in furnace; a local furnace build patched to write it as type 8 (`vgmOps.cpp`, two
  cases) gives the register reference: the chip run and the 40 ESFM demos write the same registers at
  the same samples as the port up to the song's end. the Java ESFMu is checked against the C one fed
  the same queue, sample for sample: identical on all of them. the chip run through mdplayer: pitch
  259/259, envelope 0.9997
* VERA likewise (the same patch, type 9, the registers only): the chip run and the 11 X16 demos write
  the same PSG and PCM registers as furnace up to the song's end, and the Java core matches the x16
  emulator's C sample for sample on all 12. against furnace's own renders (which blip_buf high-passes,
  so ours is high-passed too): the chip run 0.993, Identity_Believer (PCM) 0.996, the others 0.72 ..
  0.89, their level within 0.5 dB of furnace's second by second; where it isn't, two channels play the
  same pitch and their sum follows their phase, which the 44.1 kHz timing of a VGM moves
* Sound Unit likewise (type 10): the chip run and the 9 demos (8 in specs2, one multichip) write the
  same registers as furnace up to the song's end, and the Java core matches furnace's `su.cpp` sample
  for sample on all 10. against furnace's renders: the chip run 0.9999 at the same level, atmosphere
  0.997, rastaline_dub 0.999, Tim_Follin 0.997, thick bass test 0.989. its diff found the pitch
  tables built with `(float) n / 12.0f` where furnace divides by a double `12.0`: one note in
  atmosphere came out 1 off; fixed in `DivPitchTable` and `DivEngine`, the other demos unchanged
* the direct systems are rendered alone (`DirWav`) and compared with furnace's per-system render
  (`-outmode persys`, which leaves out the system volume, post amp and master volume): GB, NES, SNES,
  SID3, 5E01, the SMS TI chips, AY8910, Pong and µPD1771C chip runs, and the demos tried (all 14
  AY8910-only demos, 456nm_TI994A, samba_do_SID, the SNES echo demo) are sample-exact. YMU759 through
  mdplayer: pitch within 0.1 % on every note, envelope 0.9998
* the whole export against furnace's own `-vgmout`: 169 of the 482 demos are byte-identical (the export
  goes on past the loop until every channel has played a note again, moving the loop on, as furnace's
  automatic trailing ticks do); the others carry systems furnace cannot export or mdplayer plays direct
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
* effects that live in furnace's `acquire()` are not in a VGM, in furnace either: the AY's PSG DAC and
  timer effects play since the AY8910 plays direct, but the VRC6 pulses' and MMC5's PCM modes and the
  SID's PCM channel stay silent
* YMU759 is furnace's pretend MA-2, an OPL3 at 48 kHz (13.824 MHz) whose 17th channel drives the Y8950's
  ADPCM registers, which an OPL3 has not, so it is silent in furnace too; it goes out as an OPL3. mdsound's
  Nuked OPL3 assumed the 14.318 MHz clock (3.6 % sharp at 13.824 MHz); it follows the VGM's clock now
* Amiga: Paula holds its last sample when a channel stops; `PaulaSoundInst` takes the DC off (10 Hz)
  as furnace's output has none, and furnace's interrupt handler is not dumped: it only turns off a
  sample that does not loop, which then loops the silent word at $400 instead
* SID: reSID loses a gate write that lands on the cycle its ADSR counter steps (the hardware's delay
  bug), and the note starts one counter wrap (~30 ms) late. furnace writes on other cycles and never hits
  it; `SidSoundInst` clocks one cycle first when the step is pending (`Sid.envelopeStepPending`)
