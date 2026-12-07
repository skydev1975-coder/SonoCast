package android.media;
public class AudioRecord { public int getState(){return 0;} public static class Builder { public Builder setAudioFormat(AudioFormat f){return this;} public Builder setBufferSizeInBytes(int n){return this;} public Builder setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration c){return this;} public AudioRecord build(){return null;} } }
