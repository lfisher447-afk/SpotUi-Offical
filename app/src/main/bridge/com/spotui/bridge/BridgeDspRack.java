package com.spotui.bridge;

/**
 * Encapsulated Pro VoIP DSP & Keep-Alive Mixer Rack for MicBridgeDaemon v3.5.0.
 * Handles HPF/LPF shaping, noise gate, voice AGC, adaptive attack/release ducking,
 * vocal presence boost, clickless arm ramp, TPDF dither, and soft-knee limiting.
 */
final class BridgeDspRack {

    static final class ProcessResult {
        float musicRms;
        float micRms;
        float outPeak;
        int duckPct;
        int clips;
    }

    private float voiceDuckEnv = 1.0f;
    private float rampEnv = 0.0f;
    private float agcGain = 1.0f;

    private float hpPrevX0 = 0f, hpPrevY0 = 0f;
    private float hpPrevX1 = 0f, hpPrevY1 = 0f;
    private float lpState0 = 0f, lpState1 = 0f;
    private float voicePrev = 0f;
    private int ditherSign = 1;

    void reset() {
        voiceDuckEnv = 1.0f;
        rampEnv = 0.0f;
        agcGain = 1.0f;
        hpPrevX0 = hpPrevY0 = 0f;
        hpPrevX1 = hpPrevY1 = 0f;
        lpState0 = lpState1 = 0f;
        voicePrev = 0f;
        ditherSign = 1;
    }

    void fillKeepAliveSilence(short[] outBuf, int sampleCount, boolean ditherEnabled) {
        for (int i = 0; i < sampleCount; i++) {
            outBuf[i] = ditherEnabled ? (short) ((i & 1) == 0 ? 1 : -1) : 0;
        }
    }

    ProcessResult processBlock(
            short[] musicBuf,
            int captureChannels,
            boolean hasMusic,
            short[] micBuf,
            int readMic,
            short[] outBuf,
            int framesToWrite,
            int injectChannels,
            int sampleRate,
            int stepMs,
            int fadeRampMs,
            float gain,
            float vGain,
            float masterOutGain,
            boolean muteMusic,
            boolean duckOnVoice,
            float duckDepth,
            float duckThreshold,
            int duckAttackMs,
            int duckReleaseMs,
            boolean micNoiseGateEnabled,
            float micNoiseGateThreshold,
            boolean agcVoiceEnabled,
            float agcVoiceTarget,
            float voicePresenceBoost,
            int musicHpHz,
            int musicLpHz,
            boolean limiterEnabled,
            float limiterKnee,
            boolean ditherEnabled,
            String stereoBiasMode
    ) {
        ProcessResult outRes = new ProcessResult();

        if (fadeRampMs > 0 && rampEnv < 1.0f) {
            float rampStep = (float) stepMs / Math.max(stepMs, fadeRampMs);
            rampEnv = Math.min(1.0f, rampEnv + rampStep);
        } else {
            rampEnv = 1.0f;
        }

        double micRmsVal = 0.0;
        if (readMic > 0) {
            long sumMicSq = 0L;
            for (int i = 0; i < readMic; i++) {
                long s = micBuf[i];
                sumMicSq += s * s;
            }
            micRmsVal = Math.sqrt((double) sumMicSq / readMic);
        }
        outRes.micRms = (float) Math.min(1.0, micRmsVal / 16000.0);

        if (agcVoiceEnabled && readMic > 0 && micRmsVal > 140.0) {
            float desired = (float) Math.max(0.7, Math.min(2.4, agcVoiceTarget / Math.max(micRmsVal, 100.0)));
            agcGain = agcGain * 0.88f + desired * 0.12f;
        } else {
            agcGain = agcGain * 0.92f + 1.0f * 0.08f;
        }

        boolean gateOpen = !micNoiseGateEnabled || micRmsVal >= micNoiseGateThreshold;

        if (duckOnVoice && readMic > 0 && vGain > 0.05f) {
            float targetDuck = (micRmsVal > duckThreshold) ? duckDepth : 1.0f;
            float attackAlpha = Math.min(1f, (float) stepMs / Math.max(10f, duckAttackMs));
            float releaseAlpha = Math.min(1f, (float) stepMs / Math.max(20f, duckReleaseMs));
            float alpha = (targetDuck < voiceDuckEnv) ? attackAlpha : releaseAlpha;
            voiceDuckEnv += (targetDuck - voiceDuckEnv) * alpha;
        } else {
            voiceDuckEnv += (1.0f - voiceDuckEnv) * 0.25f;
        }
        outRes.duckPct = Math.round((1.0f - voiceDuckEnv) * 100f);

        float g = (muteMusic ? 0f : gain) * voiceDuckEnv * rampEnv;

        float hpAlpha = 0f;
        if (musicHpHz > 0) {
            float rc = 1.0f / (float) (2.0 * Math.PI * musicHpHz);
            float dt = 1.0f / sampleRate;
            hpAlpha = rc / (rc + dt);
        }
        float lpAlpha = 1f;
        if (musicLpHz > 0 && musicLpHz < sampleRate / 2) {
            float rc = 1.0f / (float) (2.0 * Math.PI * musicLpHz);
            float dt = 1.0f / sampleRate;
            lpAlpha = dt / (rc + dt);
        }

        long musicSumSq = 0L;
        int outPeakSample = 0;

        for (int i = 0; i < framesToWrite; i++) {
            float mL = 0f;
            float mR = 0f;
            if (hasMusic) {
                if (captureChannels == 2) {
                    mL = musicBuf[2 * i];
                    mR = musicBuf[2 * i + 1];
                } else {
                    mL = musicBuf[i];
                    mR = mL;
                }
                long monoRaw = (long) ((mL + mR) * 0.5f);
                musicSumSq += monoRaw * monoRaw;

                if (hpAlpha > 0f) {
                    float y0 = hpAlpha * (hpPrevY0 + mL - hpPrevX0);
                    hpPrevX0 = mL;
                    hpPrevY0 = y0;
                    mL = y0;

                    float y1 = hpAlpha * (hpPrevY1 + mR - hpPrevX1);
                    hpPrevX1 = mR;
                    hpPrevY1 = y1;
                    mR = y1;
                }
                if (lpAlpha < 0.99f) {
                    lpState0 += lpAlpha * (mL - lpState0);
                    lpState1 += lpAlpha * (mR - lpState1);
                    mL = lpState0;
                    mR = lpState1;
                }
            }

            float voice = 0f;
            if (gateOpen && i < readMic) {
                float rawV = micBuf[i] * vGain * agcGain;
                if (voicePresenceBoost > 0.01f) {
                    float high = rawV - voicePrev;
                    voicePrev = rawV;
                    rawV += high * voicePresenceBoost;
                }
                voice = rawV * rampEnv;
            }

            if (injectChannels == 2) {
                float oL = (mL * g + voice) * masterOutGain;
                float oR = (mR * g + voice) * masterOutGain;
                if (ditherEnabled) {
                    oL += ditherSign;
                    oR -= ditherSign;
                    ditherSign = -ditherSign;
                }
                short sL = limitSample(oL, limiterEnabled, limiterKnee, outRes);
                short sR = limitSample(oR, limiterEnabled, limiterKnee, outRes);
                outBuf[2 * i] = sL;
                outBuf[2 * i + 1] = sR;
                outPeakSample = Math.max(outPeakSample, Math.max(Math.abs((int) sL), Math.abs((int) sR)));
            } else {
                float monoM;
                if ("left".equals(stereoBiasMode)) monoM = mL;
                else if ("right".equals(stereoBiasMode)) monoM = mR;
                else monoM = (mL + mR) * 0.5f;

                float out = (monoM * g + voice) * masterOutGain;
                if (ditherEnabled) {
                    out += ditherSign;
                    ditherSign = -ditherSign;
                }
                short s = limitSample(out, limiterEnabled, limiterKnee, outRes);
                outBuf[i] = s;
                outPeakSample = Math.max(outPeakSample, Math.abs((int) s));
            }
        }

        outRes.musicRms = hasMusic && framesToWrite > 0
                ? (float) Math.min(1.0, Math.sqrt((double) musicSumSq / framesToWrite) / 16000.0)
                : 0f;
        outRes.outPeak = Math.min(1.0f, outPeakSample / 32767.0f);
        return outRes;
    }

    private static short limitSample(float sample, boolean limiterEnabled, float limiterKnee, ProcessResult outRes) {
        if (!limiterEnabled) {
            if (sample > 32767f) {
                outRes.clips++;
                return 32767;
            }
            if (sample < -32768f) {
                outRes.clips++;
                return -32768;
            }
            return (short) sample;
        }
        float abs = Math.abs(sample);
        if (abs <= limiterKnee) {
            return (short) sample;
        }
        outRes.clips++;
        final float maxOut = 32760f;
        float over = (abs - limiterKnee) / (maxOut - limiterKnee + 1e-3f);
        float limited = limiterKnee + (maxOut - limiterKnee) * (over / (1f + over));
        float signed = sample >= 0f ? limited : -limited;
        if (signed > 32767f) return 32767;
        if (signed < -32768f) return -32768;
        return (short) signed;
    }
}
