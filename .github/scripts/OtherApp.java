import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Looper;

/**
 * Another app that takes the sound for a moment, again and again, like short videos in a feed.
 * It plays silence, so that only the video's own tone is heard in the recording.
 * Usage: OtherApp transient|for-good times soundMs pauseMs [loadMs: it has the sound that long before it is heard]
 */
public class OtherApp {
    static class Shell extends ContextWrapper {
        Shell(Context base) { super(base); }
        @Override public String getPackageName() { return "com.android.shell"; }
        @Override public String getOpPackageName() { return "com.android.shell"; }
        @Override public AttributionSource getAttributionSource() {
            return new AttributionSource.Builder(2000).setPackageName("com.android.shell").build();
        }
        @Override public Context getApplicationContext() { return this; }
    }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Throwable error) { // otherwise Android only says "Killed"
            error.printStackTrace(System.out);
            System.out.flush();
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        Looper.prepareMainLooper();
        // A main thread without an app, made like scrcpy's server does it.
        Class<?> thread = Class.forName("android.app.ActivityThread");
        java.lang.reflect.Constructor<?> made = thread.getDeclaredConstructor();
        made.setAccessible(true);
        Object main = made.newInstance();
        java.lang.reflect.Field current = thread.getDeclaredField("sCurrentActivityThread");
        current.setAccessible(true);
        current.set(null, main);
        java.lang.reflect.Field system = thread.getDeclaredField("mSystemThread");
        system.setAccessible(true);
        system.setBoolean(main, true);
        Context context = new Shell((Context) thread.getDeclaredMethod("getSystemContext").invoke(main));
        AudioManager audio = create(context);
        AudioAttributes media = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build();
        int times = Integer.parseInt(args[1]), sound = Integer.parseInt(args[2]), pause = Integer.parseInt(args[3]);
        for (int i = 0; i < times; i++) {
            AudioFocusRequest request = new AudioFocusRequest.Builder("for-good".equals(args[0])
                ? AudioManager.AUDIOFOCUS_GAIN : AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(media).setOnAudioFocusChangeListener(change -> { }).build();
            int answer = audio.requestAudioFocus(request);
            if (args.length > 4) Thread.sleep(Integer.parseInt(args[4]));
            AudioTrack track = new AudioTrack.Builder().setAudioAttributes(media)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(38400).build();
            track.play();
            byte[] silence = new byte[19200]; // 100 ms
            for (long end = System.currentTimeMillis() + sound; System.currentTimeMillis() < end;) track.write(silence, 0, silence.length);
            track.stop();
            track.release();
            audio.abandonAudioFocusRequest(request);
            System.out.println("sound " + (i + 1) + ": focus " + (answer == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ? "granted" : "refused " + answer));
            Thread.sleep(pause);
        }
        System.exit(0);
    }

    private static AudioManager create(Context context) throws Exception {
        java.lang.reflect.Constructor<AudioManager> made = AudioManager.class.getDeclaredConstructor(Context.class);
        made.setAccessible(true);
        return made.newInstance(context);
    }
}
