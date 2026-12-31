package net.wyfang.notificationmanager;

import android.os.Process;
import java.io.*;
import java.lang.reflect.Method;
import java.util.List;

/** Runs in a separate app_process. Validate the installed UID before each operation. */
public final class NotificationWorker {
    private final Object notifications, packages;
    private final Method uidFor;
    private final Class<?> api;
    private NotificationSettings settings;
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
        api = Class.forName(n);
        uidFor = Class.forName(p).getMethod("getPackageUid", String.class,
                android.os.Build.VERSION.SDK_INT >= 33 ? long.class : int.class, int.class);
    }

    int count(String pkg, int uid, boolean deleted) throws Exception {
        Object slice = api.getMethod("getNotificationChannelsForPackage", String.class, int.class, boolean.class).invoke(notifications, pkg, uid, deleted);
        return ((List<?>)slice.getClass().getMethod("getList").invoke(slice)).size();
    }

    String run(String pkg, int uid, String op) throws Exception {
        if (!pkg.matches("[a-zA-Z0-9_.]+") || uid / 100000 != user || uid % 100000 < 10000
                || pkg.equals("net.wyfang.notificationmanager")) return "invalid";
        Object flags = Integer.valueOf(0);
        if (uidFor.getParameterTypes()[1] == long.class) flags = Long.valueOf(0);
        if ((int)uidFor.invoke(packages, pkg, flags, user) != uid) return "changed";
        if(settings!=null){
            if(op.equals("read"))return settings.handle(pkg,uid,-1,'?');
            return settings.handle(pkg,uid,op.charAt(3)-'0',op.charAt(4));
        }
        int active = count(pkg, uid, false);
        int total = count(pkg, uid, true);
        if (op.equals("scan")) return "count " + active + " " + total;
        if (total == 0 && active == 0) return "empty";
        api.getMethod("clearData", String.class, int.class, boolean.class).invoke(notifications, pkg, uid, false);
        int remaining = count(pkg, uid, true);
        return remaining == 0 ? "done" : "remaining " + remaining;
    }

    public static void main(String[] args) throws Exception {
        if (Process.myUid() != 0 || args.length != 2) return;
        String op=args[0];
        boolean preferences=op.equals("read") || op.matches("set[0-5][01]");
        if(!preferences && !op.equals("reset") && !op.equals("scan"))return;
        NotificationWorker worker = new NotificationWorker(Integer.parseInt(args[1]));
        if(preferences)worker.settings=new NotificationSettings(worker.notifications,worker.user);
        BufferedReader input = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        String line;
        while ((line = input.readLine()) != null) {
            String[] fields = line.split(" ");
            if (fields.length != 2) return;
            String result;
            try {
                result = worker.run(fields[0], Integer.parseInt(fields[1]), op);
            } catch (Exception e) {
                result = "error";
            }
            System.out.println("NR " + fields[0] + " " + result);
            System.out.flush();
        }
    }
}
