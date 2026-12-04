package br.com.aurora;

/** Combines relative microphone level and a settled speech recognizer. */
final class VoiceEndpoint {
    private static final int RATE = 16_000;
    private float noiseFloor;
    private float speechLevel;
    private int elapsedSamples;
    private int voiceSamples;
    private int quietSamples;
    private int completedAt;

    void reset(float ambientLevel) {
        noiseFloor = Math.max(0.001f, Math.min(ambientLevel, 0.03f));
        speechLevel = 0;
        elapsedSamples = voiceSamples = quietSamples = 0;
        completedAt = -1;
    }

    void add(float rms, int samples) {
        elapsedSamples += samples;
        speechLevel = Math.max(rms, speechLevel * 0.997f);
        float threshold = Math.max(0.005f, Math.max(noiseFloor * 2.0f, speechLevel * 0.15f));
        if (rms >= threshold) {
            voiceSamples += samples;
            quietSamples = 0;
        } else {
            quietSamples += samples;
            noiseFloor += (rms - noiseFloor) * (rms < noiseFloor ? 0.15f : 0.045f);
        }
    }

    void recognizedEnd() { completedAt = elapsedSamples; }
    void recognizedContinuation() {
        completedAt = -1;
        quietSamples = 0;
    }
    boolean hasSpeech() { return voiceSamples >= RATE / 10; }
    boolean ended() {
        return hasSpeech() && quietSamples >= RATE * 13 / 20
            || completedAt >= 0 && elapsedSamples - completedAt >= RATE * 11 / 20;
    }

    boolean startTimedOut() { return !hasSpeech() && elapsedSamples >= RATE * 6; }
}
