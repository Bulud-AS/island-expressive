package jp.bulud.island.bridge;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.ContentResolver;
import android.content.ContentProviderClient;
import android.media.MediaRoute2Info;
import android.media.MediaRouter2;
import android.media.RouteDiscoveryPreference;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.Executor;

/** Shell-only Binder capability. Accepts only the installed Island UID and supported operations. */
public final class StatusBarBridge {
    private static final Set<String> KEEP = new HashSet<>(Arrays.asList("clock", "wifi", "mobile", "phone_signal", "phone_evdo_signal", "data_connection", "cdma_eri", "battery"));
    private static final List<String> MOBILE_SLOTS = Arrays.asList("mobile", "phone_signal", "phone_evdo_signal", "data_connection", "cdma_eri");
    private static final int FLAG_HIDE_WIFI = 0x10;
    private static final int FLAG_HIDE_MOBILE = 0x20;
    private static final int FLAG_HIDE_BATTERY = 0x40;
    private static final int FLAG_HIDE_CLOCK = 0x80;
    private static final List<String> FALLBACK_SLOTS = Arrays.asList(
        "alarm_clock", "alarm", "rotate", "headset", "earphone", "data_saver", "ime",
        "sync_failing", "sync_active", "nfc", "felica_lock", "tty", "speakerphone",
        "secure", "managed_profile", "cast", "vpn", "bluetooth", "camera", "microphone",
        "location", "mute", "vibrate", "volume", "zen", "network_speed", "networkspeed",
        "speed", "active_stylus", "ims", "volte", "vowifi", "hd", "5g", "signal",
        "ethernet", "hotspot", "airplane", "sensors_off", "eyes_protect", "eye_comfort",
        "power_saver", "do_not_disturb", "battery_percent",
        "clock", "wifi", "mobile", "phone_signal", "phone_evdo_signal", "data_connection", "cdma_eri", "battery"
    );
    private static final Uri URI = Uri.parse("content://jp.bulud.island.statusbar/control");
    private static volatile ContentResolver appResolver;
    private static Object activityManager;
    private static Method externalProvider;
    private static final Map<String, MediaRouter2> routers = new HashMap<>();
    private static volatile Executor mainExecutor;
    private static MediaRouter2 routerFor(Context shellContext, String targetPkg) {
        if (Build.VERSION.SDK_INT < 30) return null;
        Executor exec = mainExecutor;
        if (exec == null) return null;
        String key = (targetPkg == null || targetPkg.isEmpty() || "jp.bulud.island".equals(targetPkg)) ? "" : targetPkg;
        synchronized (routers) {
            MediaRouter2 cached = routers.get(key);
            if (cached != null) return cached;
            MediaRouter2 router = null;
            if (Build.VERSION.SDK_INT >= 34 && !key.isEmpty()) {
                try { router = MediaRouter2.getInstance(shellContext, key, exec, () -> { }); } catch (Exception ignored) { }
            }
            if (router == null) router = MediaRouter2.getInstance(shellContext);
            if (router != null) {
                try {
                    RouteDiscoveryPreference pref = new RouteDiscoveryPreference.Builder(
                        Collections.singletonList(MediaRoute2Info.FEATURE_LIVE_AUDIO), false).build();
                    router.registerRouteCallback(exec, new MediaRouter2.RouteCallback() { }, pref);
                } catch (Exception ignored) { }
                routers.put(key, router);
            }
            return router;
        }
    }
    private static boolean connectBluetoothDevice(final Context context, final String address) {
        BluetoothManager bm = context.getSystemService(BluetoothManager.class);
        final BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
        if (adapter == null || !adapter.isEnabled()) return false;
        BluetoothDevice target = null;
        for (BluetoothDevice d : adapter.getBondedDevices()) {
            if (address.equalsIgnoreCase(d.getAddress())) { target = d; break; }
        }
        if (target == null) return false;
        final BluetoothDevice device = target;
        return adapter.getProfileProxy(context, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                try {
                    Method connect = proxy.getClass().getMethod("connect", BluetoothDevice.class);
                    connect.invoke(proxy, device);
                } catch (Exception ignored) { }
                finally { adapter.closeProfileProxy(profile, proxy); }
            }
            @Override public void onServiceDisconnected(int profile) { }
        }, BluetoothProfile.A2DP);
    }

    private static String readMetadata(BluetoothDevice device, Method getter, String key) {
        try {
            int id = BluetoothDevice.class.getField(key).getInt(null);
            byte[] value = (byte[]) getter.invoke(device, id);
            return value == null ? null : new String(value, java.nio.charset.StandardCharsets.UTF_8);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static int readPercent(BluetoothDevice device, Method getter, String key) {
        String value = readMetadata(device, getter, key);
        try {
            int percent = Integer.parseInt(value);
            return percent >= 0 && percent <= 100 ? percent : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static Bundle deviceDetails(Context context, String address, boolean earbuds) {
        Bundle result = new Bundle();
        if (address == null || !BluetoothAdapter.checkBluetoothAddress(address)) return result;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) return result;
            BluetoothDevice device = adapter.getRemoteDevice(address);
            if (device.getBondState() != BluetoothDevice.BOND_BONDED) return result;
            Method getter = BluetoothDevice.class.getMethod("getMetadata", int.class);
            boolean separate = earbuds || Boolean.parseBoolean(readMetadata(device, getter, "METADATA_IS_UNTETHERED_HEADSET"));
            if (separate) {
                result.putBoolean("earbuds", true);
                result.putInt("left", readPercent(device, getter, "METADATA_UNTETHERED_LEFT_BATTERY"));
                result.putInt("right", readPercent(device, getter, "METADATA_UNTETHERED_RIGHT_BATTERY"));
            }
            result.putInt("battery", readPercent(device, getter, "METADATA_MAIN_BATTERY"));
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return result;
    }
    private static void writeIcons(ContentResolver resolver, String value) {
        Bundle args = new Bundle(); args.putString("value", value); args.putInt("_user", 0);
        resolver.call(Uri.parse("content://settings"), "PUT_secure", "icon_blacklist", args);
    }
    private static void applyDisable(Object manager, Method disable, Method disableForUser, int flags, Binder token) {
        if (manager == null) return;
        if (disable != null) {
            try {
                disable.invoke(manager, flags, token, "com.android.shell");
                return;
            } catch (Exception ignored) { }
        }
        if (disableForUser != null) {
            try {
                disableForUser.invoke(manager, flags, token, "com.android.shell", 0);
            } catch (Exception ignored) { }
        }
    }
    private static List<String> loadStatusIconSlots() {
        LinkedHashSet<String> all = new LinkedHashSet<>(FALLBACK_SLOTS);
        try {
            for (String raw : run("cmd", "statusbar", "get-status-icons").split("\\r?\\n")) {
                String slot = raw.trim();
                if (slot.matches("[a-zA-Z0-9_]+")) all.add(slot);
            }
        } catch (Exception ignored) { }
        return new ArrayList<>(all);
    }
    private static ContentResolver resolverFor(Context context, String authority) throws Exception {
        IBinder lifetime = new Binder();
        Object holder = externalProvider.invoke(activityManager, authority, 0, lifetime, "Island-statusbar");
        if (holder == null) throw new IOException("Provider unavailable: " + authority);
        Object provider = holder.getClass().getField("provider").get(holder);
        Constructor<ContentProviderClient> constructor = ContentProviderClient.class.getDeclaredConstructor(ContentResolver.class, Class.forName("android.content.IContentProvider"), boolean.class);
        constructor.setAccessible(true);
        ContentProviderClient client = constructor.newInstance(context.getContentResolver(), provider, true);
        return ContentResolver.wrap(client);
    }
    private static String run(String... args) throws Exception {
        java.lang.Process p = new ProcessBuilder(args).redirectErrorStream(true).start();
        ByteArrayOutputStream result = new ByteArrayOutputStream(); byte[] bytes = new byte[4096]; int n;
        while ((n = p.getInputStream().read(bytes)) >= 0) result.write(bytes, 0, n);
        if (p.waitFor() != 0) throw new IOException("System command failed");
        return result.toString("UTF-8").trim();
    }
    public static void main(String[] args) throws Exception {
        if (android.os.Process.myUid() != 2000 || args.length != 1) throw new SecurityException("ADB shell required");
        final int appUid = Integer.parseInt(args[0]);
        String installed = run("cmd", "package", "list", "packages", "-U", "--user", "0", "jp.bulud.island");
        if (!Arrays.asList(installed.split("\\r?\\n")).contains("package:jp.bulud.island uid:" + appUid)) {
            throw new SecurityException("Wrong UID");
        }
        Looper.prepareMainLooper();
        mainExecutor = new Handler(Looper.getMainLooper())::post;
        Object thread = Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null);
        Context system = (Context) thread.getClass().getMethod("getSystemContext").invoke(thread);
        Context shell = system.createPackageContext("com.android.shell", 0);
        // A package context derived from the system context can retain attribution "android".
        // Construct a standalone context for our actual shell UID/package instead.
        Class<?> impl = Class.forName("android.app.ContextImpl");
        Field packageInfo = impl.getDeclaredField("mPackageInfo"); packageInfo.setAccessible(true);
        Method createContext = impl.getDeclaredMethod("createAppContext", Class.forName("android.app.ActivityThread"), Class.forName("android.app.LoadedApk"));
        createContext.setAccessible(true);
        shell = (Context) createContext.invoke(null, thread, packageInfo.get(shell));
        final Context shellContext = shell;
        IBinder activity = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "activity");
        activityManager = Class.forName("android.app.IActivityManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, activity);
        externalProvider = Class.forName("android.app.IActivityManager").getMethod("getContentProviderExternal", String.class, int.class, IBinder.class, String.class);
        final ContentResolver settings = resolverFor(shellContext, "settings");
        appResolver = resolverFor(shellContext, "jp.bulud.island.statusbar");
        Object statusBarManager = null;
        Method disableMethod = null;
        Method disableForUserMethod = null;
        try {
            IBinder service = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "statusbar");
            Class<?> statusBarIface = Class.forName("com.android.internal.statusbar.IStatusBarService");
            statusBarManager = Class.forName("com.android.internal.statusbar.IStatusBarService$Stub").getMethod("asInterface", IBinder.class).invoke(null, service);
            try { disableMethod = statusBarIface.getMethod("disable", int.class, IBinder.class, String.class); } catch (Exception ignored) { }
            try { disableForUserMethod = statusBarIface.getMethod("disableForUser", int.class, IBinder.class, String.class, int.class); } catch (Exception ignored) { }
        } catch (Exception ignored) { }
        final Object manager = statusBarManager;
        final Method disable = disableMethod;
        final Method disableForUser = disableForUserMethod;
        final Binder token = new Binder();
        final List<String> slots = loadStatusIconSlots();
        final int[] mode = { 0 };
        final String[] original = { null };
        final Binder bridge = new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
                if (Binder.getCallingUid() != appUid) return false;
                if (code == 6) {
                    data.enforceInterface("jp.bulud.island.STATUS_BAR");
                    String address = data.readString();
                    boolean earbuds = data.readInt() != 0;
                    long identity = Binder.clearCallingIdentity();
                    Bundle details;
                    try { details = deviceDetails(shellContext, address, earbuds); }
                    finally { Binder.restoreCallingIdentity(identity); }
                    reply.writeNoException();
                    reply.writeBundle(details);
                    return true;
                }
                if (code == 3) {
                    data.enforceInterface("jp.bulud.island.STATUS_BAR");
                    String targetPkg = data.readString();
                    List<String> ids = new ArrayList<>();
                    List<String> names = new ArrayList<>();
                    List<Integer> types = new ArrayList<>();
                    List<Integer> selectedFlags = new ArrayList<>();
                    List<Integer> connectedFlags = new ArrayList<>();
                    Set<String> seenNames = new HashSet<>();
                    long identity = Binder.clearCallingIdentity();
                    try {
                        MediaRouter2 router = routerFor(shellContext, targetPkg);
                        if (router != null && Build.VERSION.SDK_INT >= 30) {
                            Set<String> selectedIds = new HashSet<>();
                            for (MediaRoute2Info r : router.getSystemController().getSelectedRoutes()) selectedIds.add(r.getId());
                            for (MediaRouter2.RoutingController c : router.getControllers()) {
                                for (MediaRoute2Info r : c.getSelectedRoutes()) selectedIds.add(r.getId());
                            }
                            for (MediaRoute2Info r : router.getRoutes()) {
                                boolean sys = Build.VERSION.SDK_INT >= 34 ? r.isSystemRoute() : r.getFeatures().contains(MediaRoute2Info.FEATURE_LIVE_AUDIO);
                                if (!sys) continue;
                                String name = r.getName() != null ? r.getName().toString() : "";
                                if (name.isEmpty()) continue;
                                int type = Build.VERSION.SDK_INT >= 34 ? r.getType() : (r.getId().contains("BUILTIN") ? 2 : 8);
                                boolean sel = selectedIds.contains(r.getId());
                                boolean conn = Build.VERSION.SDK_INT < 34 || r.getConnectionState() != MediaRoute2Info.CONNECTION_STATE_DISCONNECTED;
                                ids.add(r.getId());
                                names.add(name);
                                types.add(type);
                                selectedFlags.add(sel ? 1 : 0);
                                connectedFlags.add(conn ? 1 : 0);
                                seenNames.add(name);
                            }
                        }
                        BluetoothManager bm = shellContext.getSystemService(BluetoothManager.class);
                        BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
                        if (adapter != null && adapter.isEnabled()) {
                            for (BluetoothDevice d : adapter.getBondedDevices()) {
                                BluetoothClass bc = d.getBluetoothClass();
                                if (bc != null && bc.getMajorDeviceClass() != BluetoothClass.Device.Major.AUDIO_VIDEO) continue;
                                String name = d.getName();
                                if (name == null || name.isEmpty()) name = d.getAddress();
                                if (seenNames.contains(name)) continue;
                                ids.add("bt:" + d.getAddress());
                                names.add(name);
                                types.add(8);
                                selectedFlags.add(0);
                                connectedFlags.add(0);
                                seenNames.add(name);
                            }
                        }
                    } catch (Exception ignored) { }
                    finally { Binder.restoreCallingIdentity(identity); }
                    reply.writeNoException();
                    reply.writeInt(ids.size());
                    for (int i = 0; i < ids.size(); i++) {
                        reply.writeString(ids.get(i));
                        reply.writeString(names.get(i));
                        reply.writeInt(types.get(i));
                        reply.writeInt(selectedFlags.get(i));
                        reply.writeInt(connectedFlags.get(i));
                    }
                    return true;
                }
                if (code == 4) {
                    data.enforceInterface("jp.bulud.island.STATUS_BAR");
                    String targetPkg = data.readString();
                    String routeId = data.readString();
                    boolean ok = false;
                    long identity = Binder.clearCallingIdentity();
                    try {
                        if (routeId != null && routeId.startsWith("bt:")) {
                            ok = connectBluetoothDevice(shellContext, routeId.substring(3));
                        } else if (routeId != null && Build.VERSION.SDK_INT >= 30) {
                            MediaRouter2 router = routerFor(shellContext, targetPkg);
                            if (router != null) {
                                for (MediaRoute2Info r : router.getRoutes()) {
                                    if (routeId.equals(r.getId())) {
                                        router.transferTo(r);
                                        ok = true;
                                        break;
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) { }
                    finally { Binder.restoreCallingIdentity(identity); }
                    reply.writeNoException();
                    reply.writeInt(ok ? 1 : 0);
                    return true;
                }
                if (code == 5) {
                    data.enforceInterface("jp.bulud.island.STATUS_BAR");
                    MediaSession.Token session = data.readTypedObject(MediaSession.Token.CREATOR);
                    String command = data.readString();
                    long position = data.readLong();
                    boolean sent = false;
                    long identity = Binder.clearCallingIdentity();
                    try {
                        MediaController controller = session == null ? null : new MediaController(shellContext, session);
                        if (controller != null && command != null && "com.apple.android.music".equals(controller.getPackageName())) {
                            PlaybackState playback = controller.getPlaybackState();
                            MediaController.TransportControls controls = controller.getTransportControls();
                            if (playback != null) {
                                switch (command) {
                                    case "play": controls.play(); sent = true; break;
                                    case "pause": controls.pause(); sent = true; break;
                                    case "previous":
                                        if ((playback.getActions() & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0) {
                                            controls.skipToPrevious(); sent = true;
                                        }
                                        break;
                                    case "next":
                                        if ((playback.getActions() & PlaybackState.ACTION_SKIP_TO_NEXT) != 0) {
                                            controls.skipToNext(); sent = true;
                                        }
                                        break;
                                    case "seek":
                                        if (position >= 0) {
                                            controls.seekTo(position); sent = true;
                                        }
                                        break;
                                }
                            }
                        }
                    } catch (Exception ignored) { }
                    finally { Binder.restoreCallingIdentity(identity); }
                    reply.writeNoException();
                    reply.writeInt(sent ? 1 : 0);
                    return true;
                }
                if (code == 7) {
                    data.enforceInterface("jp.bulud.island.STATUS_BAR");
                    final boolean revokePermission = data.readInt() != 0;
                    long identity = Binder.clearCallingIdentity();
                    boolean revoked = false;
                    synchronized (token) {
                        try {
                            applyDisable(manager, disable, disableForUser, 0, token);
                            if (mode[0] != 0) writeIcons(settings, original[0]);
                            mode[0] = 0;
                        } catch (Exception ignored) { }
                        if (revokePermission) {
                            try {
                                run("pm", "revoke", "jp.bulud.island", "android.permission.WRITE_SECURE_SETTINGS");
                                revoked = true;
                            } catch (Exception ignored) { }
                            try { new File("/data/local/tmp/island-statusbar.jar").delete(); } catch (Exception ignored) { }
                            try { new File("/data/local/tmp/island-statusbar.log").delete(); } catch (Exception ignored) { }
                        }
                    }
                    Binder.restoreCallingIdentity(identity);
                    reply.writeNoException();
                    reply.writeInt(revoked ? 1 : 0);
                    new Thread(() -> {
                        try { Thread.sleep(80); } catch (InterruptedException ignored) { }
                        System.exit(0);
                    }, "Island-shutdown").start();
                    return true;
                }
                if (code != 1) return false;
                data.enforceInterface("jp.bulud.island.STATUS_BAR");
                final int nextMode = data.readInt(); // low 4 bits: 0=show, 1=trim, 2=hide all; high bits: FLAG_HIDE_*
                final int baseMode = nextMode & 0x0F;
                final int extraFlags = nextMode & ~0x0F;
                final String baseline = data.readString();
                long identity = Binder.clearCallingIdentity();
                synchronized (token) { try {
                    if (baseMode != 0) {
                        if (mode[0] == 0) original[0] = baseline;
                        int disableFlags = baseMode == 2
                            ? (0x00020000 | 0x00100000 | 0x00800000)
                            : (0x00020000 | ((extraFlags & FLAG_HIDE_CLOCK) != 0 ? 0x00800000 : 0));
                        applyDisable(manager, disable, disableForUser, disableFlags, token);
                        mode[0] = nextMode;
                        LinkedHashSet<String> blocked = new LinkedHashSet<>();
                        if (original[0] != null) {
                            for (String part : original[0].split(",")) {
                                String trimmed = part.trim();
                                if (!trimmed.isEmpty()) blocked.add(trimmed);
                            }
                        }
                        for (String slot : slots) if (slot.matches("[a-zA-Z0-9_]+")) blocked.add(slot);
                        if (baseMode == 2) {
                            blocked.addAll(KEEP);
                        } else {
                            blocked.removeAll(KEEP);
                            if ((extraFlags & FLAG_HIDE_WIFI) != 0) blocked.add("wifi");
                            if ((extraFlags & FLAG_HIDE_MOBILE) != 0) blocked.addAll(MOBILE_SLOTS);
                            if ((extraFlags & FLAG_HIDE_BATTERY) != 0) blocked.add("battery");
                            if ((extraFlags & FLAG_HIDE_CLOCK) != 0) blocked.add("clock");
                        }
                        blocked.remove("");
                        writeIcons(settings, String.join(",", blocked));
                    } else {
                        applyDisable(manager, disable, disableForUser, 0, token);
                        if (mode[0] != 0) writeIcons(settings, original[0]);
                        mode[0] = 0;
                    }
                    Bundle applied = new Bundle();
                    applied.putInt("mode", mode[0]);
                    appResolver.call(URI, "applied", null, applied);
                } catch (Exception e) { System.err.println("Icon update: " + e.getClass().getSimpleName() + ": " + e.getMessage()); }
                finally { Binder.restoreCallingIdentity(identity); } }
                return true;
            }
        };
        new Thread(() -> {
            for (;;) {
                try {
                    Bundle registration = new Bundle();
                    registration.putBinder("bridge", bridge);
                    registration.putInt("protocol", 5);
                    int currentMode;
                    synchronized (token) { currentMode = mode[0]; }
                    registration.putInt("mode", currentMode);
                    Bundle result = appResolver.call(URI, "attach", null, registration);
                    if (result == null) throw new DeadObjectException();
                }
                catch (Exception e) {
                    System.err.println("Registration: " + e.getClass().getSimpleName() + ": " + e.getMessage());
                    synchronized (token) { try { if (mode[0] != 0) { applyDisable(manager, disable, disableForUser, 0, token); writeIcons(settings, original[0]); mode[0] = 0; } } catch (Exception ignored) { } }
                    try { appResolver = resolverFor(shellContext, "jp.bulud.island.statusbar"); } catch (Exception ignored) { }
                }
                try { Thread.sleep(1000); } catch (InterruptedException ignored) { return; }
            }
        }, "Island-register").start();
        Looper.loop();
    }
}
