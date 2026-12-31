package net.wyfang.notificationmanager;

import android.os.Binder;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import java.util.HashMap;
import java.util.Map;

/** One process per batch. Keep provider access separate from channel resets. */
final class NotificationSettings {
    static final String[] KEYS={"canShowNotify","canShowBadge","canShowFloat",
            "canShowOnKeyguard","canSound","canVibrate"};
    private static final String[] SETTERS={null,"setShowBadge","setFloat",
            "setShowOnKeyguard","setSound","setVibrate"};
    private static final Uri SETTINGS=Uri.parse("content://statusbar.notification");
    private static final Uri USAGE=Uri.parse("content://com.miui.notification.notificationUsage/notification_usage");
    private final Map<String,String> usage=new HashMap<>();
    private final Object service;
    private final Class<?> api;
    private Provider resolver;

    // A standalone app_process has no registered ApplicationThread. Use a
    // binder token so Android releases each provider when the batch exits.
    private static final class Provider {
        final Binder token=new Binder();
        final Object remote, source;
        final String authority;
        final Class<?> provider=Class.forName("android.content.IContentProvider");
        final Class<?> attribution=Class.forName("android.content.AttributionSource");

        Provider(Uri uri) throws Exception {
            authority=uri.getAuthority();
            Object am=NotificationWorker.service("activity","android.app.IActivityManager");
            Object holder=Class.forName("android.app.IActivityManager").getMethod(
                    "getContentProviderExternal",String.class,int.class,android.os.IBinder.class,String.class)
                    .invoke(am,authority,0,token,"notification-manager");
            remote=holder.getClass().getField("provider").get(holder);
            Class<?> builder=Class.forName("android.content.AttributionSource$Builder");
            source=builder.getMethod("build").invoke(builder.getConstructor(int.class).newInstance(0));
        }
        Bundle call(String method,Bundle data) throws Exception {
            return (Bundle)provider.getMethod("call",attribution,String.class,String.class,String.class,Bundle.class)
                    .invoke(remote,source,authority,method,null,data);
        }
        Cursor query(String[] columns) throws Exception {
            return (Cursor)provider.getMethod("query",attribution,Uri.class,String[].class,Bundle.class,
                    Class.forName("android.os.ICancellationSignal")).invoke(remote,source,USAGE,columns,null,null);
        }
    }
    private boolean stats;

    NotificationSettings(Object service,int user) throws Exception {
        this.service=service;
        api=Class.forName("android.app.INotificationManager");
        // The Xiaomi providers address the owner by package name, without a UID.
        if(user!=0 || !"Xiaomi".equalsIgnoreCase(android.os.Build.MANUFACTURER))return;
        try {
            resolver=new Provider(SETTINGS);
        }catch(Exception ignored){}
        try{
            String[] columns={"pkgName","latestSentTime","sentCount","avgSentDaily","avgSentWeekly"};
            try(Cursor c=new Provider(USAGE).query(columns)){
                if(c==null)return;
                int pkg=c.getColumnIndexOrThrow(columns[0]), time=c.getColumnIndexOrThrow(columns[1]),
                    count=c.getColumnIndexOrThrow(columns[2]),daily=c.getColumnIndexOrThrow(columns[3]),
                    weekly=c.getColumnIndexOrThrow(columns[4]);
                while(c.moveToNext())usage.put(c.getString(pkg),c.getLong(time)+" "+c.getLong(count)
                        +" "+c.getLong(daily)+" "+c.getLong(weekly));
                stats=true;
            }
        }catch(Exception ignored){usage.clear();}
    }

    private Bundle args(String pkg){
        Bundle b=new Bundle();
        b.putString("package",pkg);
        return b;
    }

    private String read(String pkg,int uid){
        char[] flags="??????".toCharArray();
        try{
            Bundle b=resolver==null?null:resolver.call("getNotificationSettings",args(pkg));
            if(b!=null)for(int i=0;i<KEYS.length;i++)
                if(b.get(KEYS[i]) instanceof Boolean)flags[i]=b.getBoolean(KEYS[i])?'1':'0';
        }catch(Exception ignored){}
        try{
            flags[0]=(boolean)api.getMethod("areNotificationsEnabledForPackage",String.class,int.class)
                    .invoke(service,pkg,uid)?'1':'0';
        }catch(Exception ignored){}
        return new String(flags);
    }

    String handle(String pkg,int uid,int index,char desired) throws Exception {
        String flags=read(pkg,uid), result="read";
        if(index>=0){
            if(flags.charAt(index)=='?')result="unknown";
            else if(index>0 && flags.charAt(0)!='1')result="blocked";
            else if(flags.charAt(index)==desired)result="same";
            else {
                if(index==0){
                    api.getMethod("setNotificationsEnabledForPackage",String.class,int.class,boolean.class)
                            .invoke(service,pkg,uid,desired=='1');
                }else{
                    Bundle b=args(pkg);
                    b.putBoolean(KEYS[index],desired=='1');
                    resolver.call(SETTERS[index],b);
                }
                flags=read(pkg,uid);
                for(int i=0;i<3 && flags.charAt(index)!=desired;i++){
                    Thread.sleep(100);
                    flags=read(pkg,uid);
                }
                result=flags.charAt(index)==desired?"changedOK":"unverified";
            }
        }
        return result+" "+flags+" "+usage.getOrDefault(pkg,stats?"0 0 0 0":"-1 0 0 0");
    }
}
