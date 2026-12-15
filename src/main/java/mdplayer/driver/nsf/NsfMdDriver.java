package mdplayer.driver.nsf;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import mdplayer.Common;
import mdplayer.Common.EnmModel;
import mdplayer.chips.NpNesChip;
import mdplayer.driver.BaseDriver;
import mdplayer.lib.nsf.Nsf;
import mdplayer.driver.BasePlugin;
import mdsound.np.NpNesApu;
import mdsound.np.NpNesDmc;
import musicDriverInterface.MetaData;

import static java.lang.System.getLogger;


/**
 * Nsf Driver powered by NP.
 *
 * @author kumatan
 */
public class NsfMdDriver extends NsfDriver {

    private static final Logger logger = getLogger(NsfMdDriver.class.getName());

    public final Nsf nsf;

    public NsfMdDriver(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);

        this.nsf = new Nsf();
        nsf.setOptions = this::setOptions;
        nsf.enq = (l, r) -> fireEventHappened(this, "wave.buffer", l, r);
        nsf.isRealModel = model != EnmModel.RealModel;
        nsf.sampleRate = setting.getOutputDevice().getSampleRate();
        nsf.updateAtMiddle = this::updateAtMiddle;
        nsf.updateAtTrail = this::updateAtTrail;
        nsf.speed = () -> speed;
        nsf.incCounter = l -> frameCounter += l;
        nsf.getCounter = () -> frameCounter;
        nsf.updateAtDetectLoop = this::updateAtDetectLoop;
        nsf.updateAtDetectSilent = this::updateAtDetectSilent;
    }

    @Override
    public int getSongs() {
        return nsf.songs;
    }

    @Override
    public MetaData retrieveMetaData(byte[] buf, Object... args) {
        MetaData md = readHeader(buf);
        if (md != null) {
            nsf.initInfo(buf, Common.charset);
        }
        return md;
    }

    @Override
    public void init(EnmModel model, int latency, int waitTime, Object... args) {
        this.model = model;
        this.latency = latency;
        this.waitTime = waitTime;

        if (model == EnmModel.RealModel) {
            stopped = true;
            curLoop = 9999;
            return;
        }

        counter = 0;
        totalCounter = 0;
        loopCounter = 0;
        curLoop = 0;
        stopped = false;
        frameCounter = -latency - waitTime;
        speed = 1;
        speedCounter = 0;

        metaData = retrieveMetaData(dataBuf);

        nsf.getVolume = plugin.chipRegister.chip(NpNesChip.class)::getInfo;

        nsf.init(setting.getNsf().getHPF(), setting.getNsf().getLPF());
    }

    @Override
    public void processOneFrame() {
        if (model == EnmModel.RealModel) return;

        try {
            speedCounter += speed;
            while (speedCounter >= 1.0 && !stopped) {
                speedCounter -= 1.0;
                if (frameCounter > -1) {
                    //oneFrameMain();
                } else {
                    frameCounter++;
                }
            }
            //Stopped = !IsPlaying();
        } catch (Exception ex) {
            logger.log(Level.ERROR, ex.getMessage(), ex);
        }
    }

    @Override
    public void setSong(int songNo) {
        nsf.song = songNo;
    }

    @Override
    public boolean useFds() {
        return nsf.useFds;
    }

    @Override
    public boolean useFme7() {
        return nsf.useFme7;
    }

    @Override
    public boolean useMmc5() {
        return nsf.useMmc5;
    }

    @Override
    public boolean useN106() {
        return nsf.useN106;
    }

    @Override
    public boolean useVrc6() {
        return nsf.useVrc6;
    }

    @Override
    public boolean useVrc7() {
        return nsf.useVrc7;
    }

    @Override
    public int render(short[] buffer, int offset, int sampleCount) {
//        vstDelta = 0;
        return nsf.render(buffer, sampleCount / 2, offset) * 2;
    }

    @Override
    public boolean isNotRenderingOnPause() {
        return true;
    }

    private void updateAtMiddle() {
        speedCounter += speed;
        counter = (int) speedCounter;
        frameCounter++;
    }

    private void updateAtTrail(boolean playtime_detected) {
        if (!playtime_detected) curLoop = 0;
        else {
            if (totalCounter != 0) curLoop = (int) (counter / totalCounter);
            else stopped = true;
        }
    }

    private void updateAtDetectLoop(long totalCounter, long loopCounter) {
        this.totalCounter = totalCounter;
        if (this.totalCounter == 0) this.totalCounter = counter;
        this.loopCounter = loopCounter;
    }

    private void updateAtDetectSilent(long totalCounter) {
        this.totalCounter = totalCounter;
        if (this.totalCounter == 0) this.totalCounter = counter;
        loopCounter = 0;
        stopped = true;
    }

    //
    private void setOptions(byte[] bankSwitch) {
        nsf.apu.setOption(NpNesApu.OPT.UNMUTE_ON_RESET.ordinal(), setting.getNsf().getNESUnmuteOnReset() ? 1 : 0);
        nsf.apu.setOption(NpNesApu.OPT.NONLINEAR_MIXER.ordinal(), setting.getNsf().getNESNonLinearMixer() ? 1 : 0);
        nsf.apu.setOption(NpNesApu.OPT.PHASE_REFRESH.ordinal(), setting.getNsf().getNESPhaseRefresh() ? 1 : 0);
        nsf.apu.setOption(NpNesApu.OPT.DUTY_SWAP.ordinal(), setting.getNsf().getNESDutySwap() ? 1 : 0);

        nsf.dmc.setOption(NpNesDmc.OPT.ENABLE_4011.ordinal(), setting.getNsf().getDMCEnable4011() ? 1 : 0);
        nsf.dmc.setOption(NpNesDmc.OPT.ENABLE_PNOISE.ordinal(), setting.getNsf().getDMCEnablePnoise() ? 1 : 0);
        nsf.dmc.setOption(NpNesDmc.OPT.UNMUTE_ON_RESET.ordinal(), setting.getNsf().getDMCUnmuteOnReset() ? 1 : 0);
        nsf.dmc.setOption(NpNesDmc.OPT.DPCM_ANTI_CLICK.ordinal(), setting.getNsf().getDMCDPCMAntiClick() ? 1 : 0);
        nsf.dmc.setOption(NpNesDmc.OPT.NONLINEAR_MIXER.ordinal(), setting.getNsf().getDMCNonLinearMixer() ? 1 : 0);
        nsf.dmc.setOption(NpNesDmc.OPT.RANDOMIZE_NOISE.ordinal(), setting.getNsf().getDMCRandomizeNoise() ? 1 : 0);
        nsf.dmc.setOption(NpNesDmc.OPT.TRI_MUTE.ordinal(), setting.getNsf().getDMCTRImute() ? 1 : 0);
        nsf.dmc.setOption(NpNesDmc.OPT.RANDOMIZE_TRI.ordinal(), setting.getNsf().getDMCRandomizeTRI() ? 1 : 0);
        nsf.dmc.setOption(NpNesDmc.OPT.DPCM_REVERSE.ordinal(), setting.getNsf().getDMCDPCMReverse() ? 1 : 0);

        if (useFds()) {
            boolean write_enable = !setting.getNsf().getFDSWriteDisable8000();
            nsf.fds.setOption(0, setting.getNsf().getFDSLpf());
            nsf.fds.setOption(1, setting.getNsf().getFDS4085Reset() ? 1 : 0);
            nsf.mem.setFDSMode(write_enable);
            // the bank's FDS mode is the $5FF6/$5FF7 banking and the $6000-$7FFF image, an FDS rip needs it
            // whatever the setting says; the write protection is Nsf's guard
            nsf.bank.setFDSMode(true);
            nsf.fdsWriteProtect8000 = !write_enable;
            nsf.bank.setBankDefault(6, bankSwitch[6] & 0xff);
            nsf.bank.setBankDefault(7, bankSwitch[7] & 0xff);
        } else {
            nsf.mem.setFDSMode(false);
            nsf.bank.setFDSMode(false);
            nsf.fdsWriteProtect8000 = false;
        }
        if (useN106()) {
            nsf.n106.setOption(0, setting.getNsf().getN160Serial() ? 1 : 0);
        }
        if (useMmc5()) {
            nsf.mmc5.setOption(0, setting.getNsf().getMMC5NonLinearMixer() ? 1 : 0);
            nsf.mmc5.setOption(1, setting.getNsf().getMMC5PhaseRefresh() ? 1 : 0);
        }
    }

    @Override
    public String getName() {
        return "NSF";
    }
}
