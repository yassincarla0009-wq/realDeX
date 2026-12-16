/** Disconnects Screen Cast (Wi-Fi display). Run as adb shell: CLASSPATH=/data/local/tmp/stopcast.dex app_process / StopCast */
public class StopCast {
    public static void main(String[] a) throws Exception {
        Object dmg = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null);
        dmg.getClass().getMethod("disconnectWifiDisplay").invoke(dmg);
        System.out.println("cast disconnect requested");
    }
}
