package com.realdex.desktop;

import android.os.IBinder;
import android.view.InputDevice;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Moves every external mouse (and keyboard/touchpad) to the TV display, or back to the phone.
 * Runs as the adb shell user, which may associate input devices with displays:
 *   adb push mousetv.dex /data/local/tmp/
 *   (realDeX runs it through Stellar: CLASSPATH=<realDeX apk> app_process / com.realdex.desktop.MouseToTv tv)
 */
public class MouseToTv {

    public static void main(String[] args) throws Exception {
        String cmd = args.length > 0 ? args[0] : "tv";
        Object im = service("input", "android.hardware.input.IInputManager$Stub");

        String tvId = null, tvName = null;
        if (!cmd.equals("phone")) {
            Object dmg = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null);
            int[] ids = (int[]) dmg.getClass().getMethod("getDisplayIds").invoke(dmg);
            for (int id : ids) {
                if (id == 0) continue;
                Object info = dmg.getClass().getMethod("getDisplayInfo", int.class).invoke(dmg, id);
                String uid = (String) field(info, "uniqueId");
                if (uid != null && (uid.startsWith("wifi:") || uid.startsWith("local:"))) {
                    tvId = uid;
                    tvName = (String) field(info, "name");
                    break;
                }
            }
            if (tvId == null && !cmd.equals("status")) {
                System.out.println("No TV found. Start casting first.");
                return;   // (no System.exit: realDeX Remote calls this from its own process)
            }
            System.out.println("TV: " + tvName + " (" + tvId + ")");
        }

        int[] devIds = (int[]) im.getClass().getMethod("getInputDeviceIds").invoke(im);
        Method getDev = im.getClass().getMethod("getInputDevice", int.class);
        int moved = 0;
        for (int id : devIds) {
            InputDevice d = (InputDevice) getDev.invoke(im, id);
            if (d == null || !isExternal(d)) continue;
            boolean pointer = d.supportsSource(InputDevice.SOURCE_MOUSE) || d.supportsSource(InputDevice.SOURCE_TOUCHPAD);
            boolean keyboard = d.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC;
            if (!pointer && !keyboard) continue;
            String desc = d.getDescriptor();
            if (cmd.equals("status")) {
                System.out.println((pointer ? "mouse    " : "keyboard ") + d.getName() + "  " + desc);
                continue;
            }
            if (cmd.equals("phone")) {
                call(im, "removeUniqueIdAssociationByDescriptor", desc);
                System.out.println("back to phone: " + d.getName());
            } else {
                call(im, "addUniqueIdAssociationByDescriptor", desc, tvId);
                System.out.println("on the TV:     " + d.getName());
            }
            moved++;
        }
        if (moved == 0 && !cmd.equals("status")) System.out.println("No external mouse or keyboard found.");
    }

    static boolean isExternal(InputDevice d) {
        try { return (Boolean) InputDevice.class.getMethod("isExternal").invoke(d); }
        catch (Exception e) { return !d.isVirtual(); }
    }

    static Object service(String name, String stub) throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
        return Class.forName(stub).getMethod("asInterface", IBinder.class).invoke(null, b);
    }

    static Object field(Object o, String name) throws Exception {
        Field f = o.getClass().getField(name);
        return f.get(o);
    }

    static void call(Object o, String name, Object... args) throws Exception {
        for (Method m : o.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                m.invoke(o, args);
                return;
            }
        }
        throw new NoSuchMethodException(name);
    }
}
