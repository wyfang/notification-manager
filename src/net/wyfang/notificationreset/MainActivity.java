package net.wyfang.notificationreset;

import android.app.*;
import android.content.pm.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    static final int INK=0xff142d2a, GREEN=0xff136755, SOFT=0xffe0f2ea, MUTED=0xff586c68,
            BG=0xfff4f7f6, WHITE=0xffffffff, RED=0xffb53532;
    final List<Entry> all=new ArrayList<>(), visible=new ArrayList<>();
    final Set<Entry> selected=new LinkedHashSet<>();
    final ExecutorService io=Executors.newSingleThreadExecutor(), icons=Executors.newFixedThreadPool(2);
    final android.util.LruCache<String,Drawable> cache=new android.util.LruCache<>(72);
    final Handler main=new Handler(Looper.getMainLooper());
    final Rows rows=new Rows();
    boolean system, busy=true;
    TextView status, clear, scope, scan, empty;
    EditText query;
    ListView list;
    final List<View> controls=new ArrayList<>();

    static final class Entry {
        final ApplicationInfo info;
        final String pkg, name;
        final boolean system;
        String count="";
        Entry(ApplicationInfo a, PackageManager pm) {
            info=a; pkg=a.packageName;
            name=a.loadLabel(pm).toString().replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").trim();
            system=(a.flags & (ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
        }
    }

    int dp(int x) { return Math.round(x*getResources().getDisplayMetrics().density); }
    GradientDrawable box(int color,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    LinearLayout line(boolean vertical) {
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL); return v;
    }
    TextView label(String s,int size,int color,boolean bold) {
        TextView t=new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER_VERTICAL); return t;
    }
    TextView action(String name,Runnable task) {
        TextView t=label(name,14,GREEN,true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22096952),box(SOFT,14),null));
        t.setOnClickListener(v->{if(!busy)task.run();});
        t.setFocusable(true); controls.add(t); return t;
    }
    LinearLayout.LayoutParams lp(int w,int h,int weight) {
        return new LinearLayout.LayoutParams(w,h<0?h:dp(h),weight);
    }
    void gap(LinearLayout v,int h){v.addView(new Space(this),-1,dp(h));}

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setDecorFitsSystemWindows(false);
        LinearLayout body=line(true); body.setBackgroundColor(BG);
        body.setOnApplyWindowInsetsListener((v,in)->{
            Insets i=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(i.left+dp(16),i.top+dp(10),i.right+dp(16),i.bottom+dp(12));return in;
        });
        LinearLayout head=line(false);
        head.addView(label("通知重置",26,INK,true),lp(0,52,1));
        scan=action("读取渠道",()->runBatch(false,new ArrayList<>(visible)));
        head.addView(scan,lp(dp(94),44,0));
        body.addView(head,-1,-2); gap(body,10);
        LinearLayout search=line(false);
        query=new EditText(this);
        query.setTextSize(15); query.setTextColor(INK); query.setHintTextColor(MUTED);
        query.setHint("搜索应用名或包名"); query.setSingleLine(true);
        query.setPadding(dp(14),0,dp(8),0); query.setBackground(box(WHITE,14));
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        query.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable e){filter();}
        });
        controls.add(query);
        search.addView(query,lp(0,48,1));search.addView(new Space(this),dp(8),1);
        scope=action("第三方 ▾",()->new AlertDialog.Builder(this).setTitle("应用范围")
                .setItems(new String[]{"第三方应用","系统应用"},(d,n)->{
                    system=n==1;scope.setText(system?"系统 ▾":"第三方 ▾");filter();
                }).show());
        search.addView(scope,lp(dp(94),48,0));body.addView(search,-1,-2);gap(body,10);
        LinearLayout bar=line(false);
        String[] choices={"全选","反选","取消全选"};
        for(int i=0;i<3;i++){
            final int op=i;
            if(i>0)bar.addView(new Space(this),dp(8),1);
            bar.addView(action(choices[i],()->{
                for(Entry a:visible){
                    if(op==0)selected.add(a);
                    else if(op==2 || !selected.add(a))selected.remove(a);
                }
                update();
            }),lp(0,44,1));
        }
        body.addView(bar,-1,-2);
        status=label("正在加载应用…",13,MUTED,false);body.addView(status,-1,dp(40));
        FrameLayout area=new FrameLayout(this);area.setBackground(box(WHITE,20));area.setClipToOutline(true);
        list=new ListView(this);list.setAdapter(rows);
        list.setDivider(new ColorDrawable(0xffeef2f0));list.setDividerHeight(dp(1));
        list.setOnItemClickListener((p,v,i,id)->{
            if(busy)return;
            Entry a=visible.get(i);if(!selected.add(a))selected.remove(a);update();
        });
        empty=label("",15,MUTED,false);empty.setGravity(Gravity.CENTER);
        area.addView(list);area.addView(empty);list.setEmptyView(empty);
        body.addView(area,lp(-1,0,1));gap(body,12);
        clear=action("清空",this::confirm);clear.setTextSize(17);clear.setTextColor(WHITE);
        body.addView(clear,-1,dp(54));
        setContentView(body);
        body.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) {
                configureBars(view);
            }
            public void onViewDetachedFromWindow(View view) {}
        });
        if (body.isAttachedToWindow()) configureBars(body);
        setBusy(true);
        io.execute(()->{
            List<Entry> found=new ArrayList<>();
            PackageManager pm=getPackageManager();
            for(ApplicationInfo a:pm.getInstalledApplications(0)){
                if(a.uid%100000<10000 || a.packageName.equals(getPackageName()))continue;
                found.add(new Entry(a,pm));
            }
            Collator c=Collator.getInstance(Locale.CHINA);
            found.sort((a,b)->c.compare(a.name,b.name));
            main.post(()->{all.addAll(found);setBusy(false);filter();});
        });
    }

    private void configureBars(View view) {
        WindowInsetsController controller = view.getWindowInsetsController();
        if (controller == null) return;
        int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        controller.setSystemBarsAppearance(lightBars, lightBars);
    }

    void setBusy(boolean value){
        busy=value;for(View v:controls)v.setEnabled(!value);
        list.setEnabled(!value); update();
    }
    void filter(){
        selected.clear();visible.clear();
        String term=query.getText().toString().trim().toLowerCase(Locale.ROOT);
        for(Entry a:all)if(a.system==system && (a.name.toLowerCase(Locale.ROOT).contains(term)
                || a.pkg.toLowerCase(Locale.ROOT).contains(term)))visible.add(a);
        empty.setText("没有匹配的应用");list.setSelection(0);update();
    }
    void update(){
        rows.notifyDataSetChanged();
        if(!busy)status.setText((system?"系统应用":"第三方应用")+" "+visible.size()+"    ·    已选 "+selected.size());
        boolean enabled=!busy&&!selected.isEmpty();
        scan.setEnabled(!busy&&!visible.isEmpty());
        clear.setEnabled(enabled);clear.setBackground(box(enabled?GREEN:0xff849b95,18));
        clear.setText(busy?"请稍候…":enabled?"清空所选通知渠道（"+selected.size()+"）":"清空所选通知渠道");
    }
    class Rows extends BaseAdapter {
        public int getCount(){return visible.size();}
        public Object getItem(int i){return visible.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View recycled,ViewGroup parent){
            LinearLayout row=(LinearLayout)recycled;
            if(row==null){
                row=line(false);row.setPadding(dp(14),dp(12),dp(10),dp(12));
                row.addView(new ImageView(MainActivity.this),dp(42),dp(42));
                LinearLayout desc=line(true);desc.setPadding(dp(12),0,dp(4),0);
                for(int n=0;n<2;n++){
                    TextView t=label("",n==0?16:12,n==0?INK:MUTED,n==0);
                    t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);
                    desc.addView(t,-1,-2);
                }
                row.addView(desc,lp(0,-2,1));row.addView(label("",12,GREEN,false),-2,-2);
                CheckBox check=new CheckBox(MainActivity.this);
                check.setButtonTintList(ColorStateList.valueOf(GREEN));check.setClickable(false);
                check.setFocusable(false);row.addView(check,-2,dp(40));
            }
            Entry a=visible.get(i);boolean chosen=selected.contains(a);
            row.setBackgroundColor(chosen?0xffeaf7f1:WHITE);
            ImageView iv=(ImageView)row.getChildAt(0);iv.setTag(a);
            Drawable image=cache.get(a.pkg);iv.setImageDrawable(image);
            if(image==null&&!icons.isShutdown())icons.execute(()->{
                if(cache.get(a.pkg)!=null){main.post(()->{if(iv.getTag()==a)iv.setImageDrawable(cache.get(a.pkg));});return;}
                try{
                    Drawable d=a.info.loadIcon(getPackageManager());cache.put(a.pkg,d);
                    main.post(()->{if(iv.getTag()==a)iv.setImageDrawable(d);});
                }catch(RuntimeException ignored){}
            });
            LinearLayout desc=(LinearLayout)row.getChildAt(1);
            ((TextView)desc.getChildAt(0)).setText(a.name);
            ((TextView)desc.getChildAt(1)).setText(a.pkg);
            ((TextView)row.getChildAt(2)).setText(a.count);
            ((CheckBox)row.getChildAt(3)).setChecked(chosen);
            return row;
        }
    }

    void confirm(){
        ArrayList<Entry> targets=new ArrayList<>(selected);
        if(targets.isEmpty())return;
        StringBuilder msg=new StringBuilder("将移除当前通知、全部通知渠道并重置通知偏好。保留应用数据。\n\n操作不可撤销。部分渠道不会自动重建，可能漏收消息或交易提醒。");
        if(system)msg.append("\n\n包含系统应用，可能影响重要系统提醒。");
        for(Entry a:targets)msg.append("\n\n").append(a.name).append("\n").append(a.pkg);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("清空 "+targets.size()+" 个应用的通知渠道？")
                .setMessage(msg.toString()).setNegativeButton("取消",null)
                .setPositiveButton("确定清空",(d,i)->runBatch(true,targets)).create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(RED);
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }

    void runBatch(boolean apply,List<Entry> targets){
        if(busy||targets.isEmpty())return;
        setBusy(true);status.setText("等待 Root 授权…");
        io.execute(()->{
            int done=0,skipped=0,failed=0,processed=0;
            StringBuilder problems=new StringBuilder();
            java.lang.Process proc=null;
            ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
            try{
                String apk=getApplicationInfo().sourceDir;
                if(!apk.matches("/[a-zA-Z0-9._/+=~-]+"))throw new IOException();
                String cmd="CLASSPATH='"+apk+"' /system/bin/app_process /system/bin "
                        +NotificationWorker.class.getName()+(apply?" reset ":" scan ")+android.os.Process.myUid()/100000;
                proc=new ProcessBuilder("su","-c",cmd).redirectErrorStream(true).start();
                final java.lang.Process child=proc;
                timer.schedule(child::destroyForcibly,120,TimeUnit.SECONDS);
                try(BufferedReader out=new BufferedReader(new InputStreamReader(proc.getInputStream(),"UTF-8"));
                    PrintWriter input=new PrintWriter(proc.getOutputStream(),true)){
                    for(Entry a:targets){
                        input.println(a.pkg+" "+a.info.uid);
                        String reply, prefix="NR "+a.pkg+" ";
                        do {reply=out.readLine();if(reply==null)throw new EOFException();}
                        while(!reply.startsWith(prefix));
                        String value=reply.substring(prefix.length());
                        String indicator;
                        if(value.startsWith("count ")&&!apply){
                            String[] counts=value.split(" ");
                            indicator=counts[1]+" 个";done++;
                        } else if(apply && value.equals("done")){
                            indicator="已清空";done++;
                        } else if(apply && value.equals("empty")){
                            indicator="无渠道";skipped++;
                        } else {
                            failed++;
                            indicator=value.startsWith("remaining ")?"仍有 "+value.substring(10)+" 个":
                                    value.equals("changed")?"应用已变更":"未确认";
                            problems.append("\n").append(a.name).append(" · ").append(indicator);
                        }
                        final int progress=++processed;
                        main.post(()->{
                            a.count=indicator;
                            if(progress%10==0||progress==targets.size()){
                                status.setText((apply?"正在清空 ":"正在读取 ")+progress+" / "+targets.size());
                                rows.notifyDataSetChanged();
                            }
                        });
                    }
                }
            }catch(Exception e){
                problems.append("\n未能确认 ").append(targets.size()-processed)
                        .append(" 项。请检查 Root 授权和系统兼容性，重新读取渠道。");
                failed+=targets.size()-processed;
            }finally{
                timer.shutdownNow();
                if(proc!=null)proc.destroy();
            }
            final boolean show=apply||failed>0;
            final String summary=(apply?"已清空 "+done+" 个，原本为空 "+skipped+" 个":"已读取 "+done+" 个")
                    +"，未确认或未清空 "+failed+" 个。"+problems;
            main.post(()->{
                if(isDestroyed()||isFinishing())return;
                if(apply)selected.clear();
                setBusy(false);
                if(show)new AlertDialog.Builder(this).setTitle(apply?"清空结果":"读取结果")
                        .setMessage(summary).setPositiveButton("知道了",null).show();
            });
        });
    }
    @Override protected void onDestroy(){
        icons.shutdownNow();io.shutdown();super.onDestroy();
    }
}
