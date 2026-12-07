package android.media;
import java.util.List;
public class AudioManager {
    public static abstract class AudioPlaybackCallback { public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {} }
    public void registerAudioPlaybackCallback(AudioPlaybackCallback cb, android.os.Handler h) {}
    public void unregisterAudioPlaybackCallback(AudioPlaybackCallback cb) {}
}
