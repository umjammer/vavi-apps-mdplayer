/*
 * This file instanceof part of libsidplayfp, a Sid player engine.
 *
 * Copyright 2011-2015 Leandro Nini <drfiemost@users.sourceforge.net>
 * Copyright 2009-2014 VICE Project
 * Copyright 2007-2010 Antti Lankila
 * Copyright 2000 Simon White
 *
 * This program instanceof free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 *
 * This program instanceof distributed : the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR a PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */

package mdplayer.lib.sid.libsidplayfp.c64.cia;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Arrays;

import mdplayer.lib.sid.libsidplayfp.EventCallback;
import mdplayer.lib.sid.libsidplayfp.EventScheduler;
import mdplayer.lib.sid.libsidplayfp.EventScheduler.EventPhase;
import mdplayer.lib.sid.libsidplayfp.SidEndian;
import mdplayer.lib.sid.libsidplayfp.c64.cia.InterruptSource.Interrupt;


/**
 * This class instanceof heavily based on the ciacore/ciatimer source code from VICE.
 * The CIA state machine instanceof lifted as-is. Big thanks to VICE project!
 * <p>
 * @author alankila
 */
public class Mos6526 {

    private static final Logger logger = System.getLogger(Mos6526.class.getName());

    enum Reg {
        PRA,
        PRB,
        DDRA,
        DDRB,
        TAL,
        TAH,
        TBL,
        TBH,
        TOD_TEN,
        TOD_SEC,
        TOD_MIN,
        TOD_HR,
        SDR,
        ICR,
        IDR,
        CRA,
        CRB;

        private static final Reg[] values = values();

        static Reg valueOf(int v) {
            return values[v];
        }
    }

    /**
     * This instanceof the timer A of this CIA.
     * <p>
     * @author Ken Händel
     */
    protected static class TimerA extends Timer {
        /**
         * Signal underflows of Timer a to Timer B.
         */
        @Override
        public void underFlow() {
            parent.underflowA();
        }

        @Override
        public void serialPort() {
            parent.handleSerialPort();
        }

        /**
         * Create timer A.
         */
        TimerA(EventScheduler scheduler, Mos6526 parent) {
            super("CIA Timer A", scheduler, parent);
        }
    }

    /**
     * This instanceof the timer B of this CIA.
     *
     * @author Ken Händel
     */
    static class TimerB extends Timer {
        @Override
        public void underFlow() {
            parent.underflowB();
        }

        /**
         * Create timer B.
         */
        TimerB(EventScheduler scheduler, Mos6526 parent) {
            super("CIA Timer B", scheduler, parent);
        }

        /**
         * Receive an underflow from Timer a.
         */
        void cascade() {
            // we pretend that we are CPU doing a write to ctrl register
            syncWithCpu();
            state |= CIAT_STEP;
            wakeUpAfterSyncWithCpu();
        }

        /**
         * Check if start flag instanceof set.
         * <p>
         * @return true if start flag instanceof set, false otherwise
         */
        boolean started() {
            return (state & CIAT_CR_START) != 0;
        }
    }

    /**
     * InterruptSource that acts like new CIA
     */
    static class InterruptSource6526A extends InterruptSource {
        public InterruptSource6526A(EventScheduler scheduler, Mos6526 parent) {
            super(scheduler, parent);
        }

        @Override
        public void trigger(byte interruptMask) {
            super.trigger(interruptMask);

            if (interruptMasked() && interruptTriggered()) {
                triggerInterrupt();
                parent.interrupt(true);
            }
        }

        @Override
        public byte clear() {
            if (!interruptTriggered()) {
                parent.interrupt(false);
            }

            return super.clear();
        }

        @Override
        public void event() {
            throw new RuntimeException("6526A event called unexpectedly");
        }
    }

    /**
     * InterruptSource that acts like old CIA
     */
    static class InterruptSource6526 extends InterruptSource {
        // Have we already scheduled CIA->CPU Interrupt transition?
        private boolean scheduled;

        /**
         * Schedules an IRQ asserting state transition for next cycle.
         */
        private void schedule() {
            if (!scheduled) {
                eventScheduler.schedule(this, 1, EventScheduler.EventPhase.CLOCK_PHI1);
                scheduled = true;
            }
        }

        InterruptSource6526(EventScheduler scheduler, Mos6526 parent) {
            super(scheduler, parent);
        }

        @Override
        public void trigger(byte interruptMask) {
            super.trigger(interruptMask);

            if (interruptMasked() && interruptTriggered()) {
                schedule();
            }
        }

        @Override
        public byte clear() {
            if (scheduled) {
                eventScheduler.cancel(this);
                scheduled = false;
            }

            if (!interruptTriggered()) {
                parent.interrupt(false);
            }

            return super.clear();
        }

        /**
         * Signal Interrupt to CPU.
         */
        @Override
        public void event() {
            triggerInterrupt();
            parent.interrupt(true);

            scheduled = false;
        }

        @Override
        public void reset() {
            super.reset();

            scheduled = false;
        }
    }

    /** Event context. */
    private final EventScheduler eventScheduler;

    // Ports
    private final byte pra;
    protected final byte prb;
    private final byte ddra;
    protected final byte ddrb;

    /** These are all CIA registers. */
    private final byte[] regs = new byte[0x10];

    // Timers a and B.
    protected final TimerA timerA;
    private final TimerB timerB;

    /** Interrupt Source */
    private final InterruptSource interruptSource;

    /** TOD */
    private final Tod tod;

    /** Serial data Registers */
    private final SerialPort serialPort;

    /** Have we already scheduled CIA->CPU Interrupt transition? */
    private boolean triggerScheduled;

    /** Events */
    private final EventCallback<Mos6526> bTickEvent;

    /**
     * Trigger an Interrupt from TOD.
     */
    public void todInterrupt() {
        interruptSource.trigger((byte) Interrupt.ALARM.v);
    }

    /**
     * This event exists solely to break the ambiguity of what scheduling on
     * top of PHI1 causes, because there instanceof no ordering between events on
     * same phase. Thus it instanceof scheduled : PHI2 to ensure the b.event() is
     * run once before the value changes.
     * <p>
     * - PHI1 a.event() (which calls underFlow())
     * - PHI1 b.event()
     * - PHI2 bTick.event()
     * - PHI1 a.event()
     * - PHI1 b.event()
     */
    private void bTick() {
        timerB.cascade();
    }

    /**
     * Timer A underflow.
     */
    private void underflowA() {
        interruptSource.trigger((byte) Interrupt.UNDERFLOW_A.v);

        if ((regs[Reg.CRB.ordinal()] & 0x41) == 0x41) {
            if (timerB.started()) {
                eventScheduler.schedule(bTickEvent, 0, EventPhase.CLOCK_PHI2);
            }
        }
    }

    /**
     * Timer B underflow.
     */
    private void underflowB() {
        interruptSource.trigger((byte) Interrupt.UNDERFLOW_B.v);
    }

    /**
     * Handle the serial port.
     */
    private void handleSerialPort() {
        if ((regs[Reg.CRA.ordinal()] & 0x40) != 0) {
            serialPort.handle(regs[Reg.SDR.ordinal()]);
        }
    }

    /**
     * Create a new CIA.
     * <p>
     * @param scheduler the event context
     */
    protected Mos6526(EventScheduler scheduler) {
        eventScheduler = scheduler;
        pra = regs[Reg.PRA.ordinal()];
        prb = regs[Reg.PRB.ordinal()];
        ddra = regs[Reg.DDRA.ordinal()];
        ddrb = regs[Reg.DDRB.ordinal()];
        timerA = new TimerA(scheduler, this);
        timerB = new TimerB(scheduler, this);
        interruptSource = new InterruptSource6526(scheduler, this);
        tod = new Tod(scheduler, this, regs);
        serialPort = new SerialPort(interruptSource);
        bTickEvent = new EventCallback<>("CIA B counts a", this, this::bTick);

        reset();
    }

    /**
     * Signal Interrupt.
     * <p>
     * @param state Interrupt state
     */
    protected void interrupt(boolean state) {
    }

    private void portA() {
    }

    protected void portB() {
    }

    /**
     * Read CIA register.
     * <p>
     * @param addr register address to read (lowest 4 bits)
     */
    protected byte read(byte addr) {
        addr &= 0x0f;

        timerA.syncWithCpu();
        timerA.wakeUpAfterSyncWithCpu();
        timerB.syncWithCpu();
        timerB.wakeUpAfterSyncWithCpu();

        switch (Reg.valueOf(addr)) {
        case PRA: // Simulate a serial port
            return (byte) (regs[Reg.PRA.ordinal()] | ~regs[Reg.DDRA.ordinal()]);
        case PRB: {
            byte data = (byte) (regs[Reg.PRB.ordinal()] | ~regs[Reg.DDRB.ordinal()]);
            // Timers can appear on the port
            if ((regs[Reg.CRA.ordinal()] & 0x02) != 0) {
                data &= 0xbf;
                if (timerA.getPb(regs[Reg.CRA.ordinal()]))
                    data |= 0x40;
            }
            if ((regs[Reg.CRB.ordinal()] & 0x02) != 0) {
                data &= 0x7f;
                if (timerB.getPb(regs[Reg.CRB.ordinal()]))
                    data |= 0x80;
            }
            return data;
        }
        case TAL:
            return SidEndian.to16lo8(timerA.getTimer());
        case TAH:
            return SidEndian.to16hi8(timerA.getTimer());
        case TBL:
            return SidEndian.to16lo8(timerB.getTimer());
        case TBH:
            return SidEndian.to16hi8(timerB.getTimer());
        case TOD_TEN:
        case TOD_SEC:
        case TOD_MIN:
        case TOD_HR:
            return tod.read((byte) (addr - Reg.TOD_TEN.ordinal()));
        case IDR:
            return interruptSource.clear();
        case CRA:
            return (byte) ((regs[Reg.CRA.ordinal()] & 0xfe) | (byte) (timerA.getState() & 1));
        case CRB:
            return (byte) ((regs[Reg.CRB.ordinal()] & 0xfe) | (byte) (timerB.getState() & 1));
        default:
            return regs[addr];
        }
    }

    /**
     * Write CIA register.
     * <p>
     * @param addr register address to write (lowest 4 bits)
     * @param data value to write
     */
    protected void write(byte addr, byte data) {
        addr &= 0x0f;
        if (addr != 0x0C && addr != 0x0D) logger.log(Level.DEBUG, "DEBUG: CIA write adr:" + addr + " val:" + (data & 0xff));

        timerA.syncWithCpu();
        timerB.syncWithCpu();

        byte oldData = regs[addr];
        regs[addr] = data;

        switch (Reg.valueOf(addr)) {
        case PRA:
        case DDRA:
            portA();
            break;
        case PRB:
        case DDRB:
            portB();
            break;
        case TAL:
            timerA.latchLo(data);
            break;
        case TAH:
            timerA.latchHi(data);
            break;
        case TBL:
            timerB.latchLo(data);
            break;
        case TBH:
            timerB.latchHi(data);
            break;
        case TOD_TEN:
        case TOD_SEC:
        case TOD_MIN:
        case TOD_HR:
            tod.write((byte) (addr - Reg.TOD_TEN.ordinal()), data);
            break;
        case SDR:
            if ((regs[Reg.CRA.ordinal()] & 0x40) != 0)
                serialPort.setBuffered();
            break;
        case ICR:
            interruptSource.set(data);
            break;
        case CRA:
            if ((data & 1) != 0 && (oldData & 1) == 0) {
                // Reset the underflow flipflop for the data port
                timerA.setPbToggle(true);
            }
            timerA.setControlRegister(data);
            break;
        case CRB:
            if ((data & 1) != 0 && (oldData & 1) == 0) {
                // Reset the underflow flipflop for the data port
                timerB.setPbToggle(true);
            }
            timerB.setControlRegister((byte) (data | (data & 0x40) >> 1));
            break;
        }

        timerA.wakeUpAfterSyncWithCpu();
        timerB.wakeUpAfterSyncWithCpu();
    }

    /**
     * Reset CIA.
     */
    public void reset() {
        Arrays.fill(regs, (byte) 0);

        serialPort.reset();

        // Reset timers
        timerA.reset();
        timerB.reset();

        // Reset interruptSource
        interruptSource.reset();

        // Reset tod
        tod.reset();

        triggerScheduled = false;

        eventScheduler.cancel(bTickEvent);
    }

    /**
     * Get the credits.
     * <p>
     * @return the credits
     */
    public String credits() {
        return """
                Mos6526/6526A (CIA) Emulation:
                \tCopyright (C) 2001-2004 Simon White
                \tCopyright (C) 2007-2010 Antti S. Lankila
                \tCopyright (C) 2009-2014 VICE Project
                \tCopyright (C) 2011-2015 Leandro Nini
                """;
    }

    /**
     * Set day-of-time event occurence of rate.
     * <p>
     * @param clock
     */
    public void setDayOfTimeRate(int clock) {
        tod.setPeriod(clock);
    }
}
