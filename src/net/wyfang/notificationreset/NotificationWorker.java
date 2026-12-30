package net.wyfang.notificationreset;

import android.os.Process;
import java.io.*;
import java.lang.reflect.Method;
import java.util.List;

/** Runs in a separate app_process. Only the notification service can be modified. */
public final class NotificationWorker {
    private final Object notifications, packages;
    private final Method read, reset, uidFor;
    private final int user;

    static Object service(String name, String api) throws Exception {
        Object binder = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, name);
        return Class.forName(api + "$Stub").getMethod("asInterface", android.os.IBinder.class)
                .invoke(null, binder);
    }

    NotificationWorker(int user) throws Exception {
        this.user = user;
        String n = "android.app.INotificationManager", p = "android.content.pm.IPackageManager";
        notifications = service("notification", n);
        packages = service("package", p);
        read = Class.forName(n).getMethod("getNotificationChannelsForPackage",
                String.class, int.class, boolean.class);
        reset = Class.forName(n).getMethod("clearData", String.class, int.class, boolean.class);
        uidFor = Class.forName(p).getMethod("getPackageUid", String.class,
                android.os.Build.VERSION.SDK_INT >= 33 ? long.class : int.class, int.class);
    }

    int count(String pkg, int uid, boolean deleted) throws Exception {
        Object slice = read.invoke(notifications, pkg, uid, deleted);
        return ((List<?>)slice.getClass().getMethod("getList").invoke(slice)).size();
    }

    String run(String pkg, int uid, boolean apply) throws Exception {
        if (!pkg.matches("[a-zA-Z0-9_.]+") || uid / 100000 != user || uid % 100000 < 10000
                || pkg.equals("net.wyfang.notificationreset")) return "invalid";
        Object flags = Integer.valueOf(0);
        if (uidFor.getParameterTypes()[1] == long.class) flags = Long.valueOf(0);
        if ((int)uidFor.invoke(packages, pkg, flags, user) != uid) return "changed";
        int active = count(pkg, uid, false);
        int total = count(pkg, uid, true);
        if (!apply) return "count " + active + " " + total;
        if (total == 0 && active == 0) return "empty";
        reset.invoke(notifications, pkg, uid, false);
        int remaining = count(pkg, uid, true);
        return remaining == 0 ? "done" : "remaining " + remaining;
    }

    public static void main(String[] args) throws Exception {
        if (Process.myUid() != 0 || args.length != 2) return;
        boolean apply = args[0].equals("reset");
        if (!apply && !args[0].equals("scan")) return;
        NotificationWorker worker = new NotificationWorker(Integer.parseInt(args[1]));
        BufferedReader input = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        String line;
        while ((line = input.readLine()) != null) {
            String[] fields = line.split(" ");
            if (fields.length != 2) return;
            String result;
            try {
                result = worker.run(fields[0], Integer.parseInt(fields[1]), apply);
            } catch (Exception e) {
                result = "error";
            }
            System.out.println("NR " + fields[0] + " " + result);
            System.out.flush();
        }
    }
}
