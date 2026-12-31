package net.wyfang.notificationmanager;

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
    static final String[] TABS={"允许通知","桌面角标","悬浮通知","锁屏通知","发声","振动","通知类别"};
    static final String[] SCOPES={"全部应用","第三方应用","系统应用"};
    static final String[] SORT={"按发送时间排序","按发送频率排序","按名称排序","按类别数量排序"};
    static final String[] FILTER={"全部状态","仅显示已开启","仅显示已关闭"};
    static final int CHANNELS=6;
    boolean busy=true, countsLoaded;
    int tab,range,order,filterMode;
    TextView status, clear, scope, scan, empty, enable, sorting, state;
    final List<TextView> tabs=new ArrayList<>();
    HorizontalScrollView strip;
    EditText query;
    ListView list;
    final List<View> controls=new ArrayList<>();

    static final class Entry {
        final ApplicationInfo info;
        final String pkg, name;
        final boolean system;
        String flags="??????";
        int count=-1;
        long last=-1, sent, daily;
        boolean blocked(int tab){return tab>0 && tab<CHANNELS && flags.charAt(0)!='1';}
        boolean eligible(int tab){return tab==CHANNELS || (!blocked(tab) && flags.charAt(tab)!='?');}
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

    @Override public void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        getWindow().setDecorFitsSystemWindows(false);
        LinearLayout body=line(true); body.setBackgroundColor(BG);
        body.setOnApplyWindowInsetsListener((v,in)->{
            Insets i=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(i.left,i.top+dp(10),i.right,i.bottom+dp(12));return in;
        });
        LinearLayout head=line(false);
        head.addView(label("通知管理",26,INK,true),lp(0,52,1));
        scan=action("刷新",this::load);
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
            public void afterTextChanged(Editable e){if(!busy)filter();}
        });
        controls.add(query);
        search.addView(query,lp(0,48,1));search.addView(new Space(this),dp(8),1);
        scope=action("全部应用 ▾",()->new AlertDialog.Builder(this).setTitle("应用范围")
                .setSingleChoiceItems(SCOPES,range,(d,n)->{
                    range=n;scope.setText(SCOPES[n]+" ▾");d.dismiss();filter();
                }).show());
        search.addView(scope,lp(dp(108),48,0));body.addView(search,-1,-2);gap(body,6);
        strip=new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setHorizontalFadingEdgeEnabled(true);
        strip.setFadingEdgeLength(dp(16));
        strip.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout rail=line(false);
        rail.setPadding(dp(16),0,dp(16),0);
        for(int i=0;i<TABS.length;i++){
            final int n=i;
            TextView t=action(TABS[i],()->switchTab(n));
            t.setPadding(dp(12),0,dp(12),0);
            tabs.add(t);rail.addView(t,lp(-2,42,0));
        }
        strip.addView(rail);body.addView(strip,-1,-2);
        LinearLayout options=line(false);
        sorting=action("",()->new AlertDialog.Builder(this).setTitle("排序")
                .setSingleChoiceItems(Arrays.copyOf(SORT,tab==CHANNELS?4:3),order,(d,n)->{
                    order=n;d.dismiss();sortRows();list.setSelection(0);update();
                }).show());
        state=action("",()->new AlertDialog.Builder(this).setTitle("筛选")
                .setSingleChoiceItems(FILTER,filterMode,(d,n)->{
                    filterMode=n;d.dismiss();filter();
                }).show());
        sorting.setBackground(null);state.setBackground(null);
        sorting.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        state.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        options.addView(sorting,lp(0,44,1));options.addView(state,lp(0,44,1));
        body.addView(options,-1,-2);
        LinearLayout bar=line(false);
        String[] choices={"全选","反选","取消全选"};
        for(int i=0;i<3;i++){
            final int op=i;
            if(i>0)bar.addView(new Space(this),dp(8),1);
            bar.addView(action(choices[i],()->{
                for(Entry a:visible){
                    if(!a.eligible(tab))continue;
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
        list.setDivider(new InsetDrawable(new ColorDrawable(0xffeef2f0),dp(96),0,dp(12),0));list.setDividerHeight(dp(1));
        list.setOnItemClickListener((p,v,i,id)->{
            if(busy)return;
            Entry a=visible.get(i);if(!a.eligible(tab))return;if(!selected.add(a))selected.remove(a);update();
        });
        empty=label("",15,MUTED,false);empty.setGravity(Gravity.CENTER);
        area.addView(list);area.addView(empty);list.setEmptyView(empty);
        body.addView(area,lp(-1,0,1));gap(body,12);
        LinearLayout actions=line(false);
        clear=action("",()->confirm(false,new ArrayList<>(selected)));
        enable=action("",()->confirm(true,new ArrayList<>(selected)));
        for(TextView button:new TextView[]{clear,enable}){
            button.setTextSize(16);button.setTextColor(WHITE);
            actions.addView(button,lp(0,52,1));
        }
        ((LinearLayout.LayoutParams)enable.getLayoutParams()).leftMargin=dp(10);
        body.addView(actions,-1,-2);
        // Keep the scrolling viewport full width. Only the first and last tabs need gutters.
        for(int i=0;i<body.getChildCount();i++){
            View child=body.getChildAt(i);
            if(child==strip)continue;
            LinearLayout.LayoutParams params=(LinearLayout.LayoutParams)child.getLayoutParams();
            params.leftMargin=params.rightMargin=dp(16);
        }
        setContentView(body);
        body.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) {
                configureBars(view);
            }
            public void onViewDetachedFromWindow(View view) {}
        });
        if (body.isAttachedToWindow()) configureBars(body);
        switchTab(0);
        load();
    }

    void load(){
        selected.clear();
        countsLoaded=false;
        setBusy(true);
        status.setText("正在加载应用…");
        io.execute(()->{
            List<Entry> found=new ArrayList<>();
            PackageManager pm=getPackageManager();
            for(ApplicationInfo a:pm.getInstalledApplications(0)){
                if(a.uid%100000<10000 || a.packageName.equals(getPackageName()))continue;
                found.add(new Entry(a,pm));
            }
            Collator c=Collator.getInstance(Locale.CHINA);
            found.sort((a,b)->c.compare(a.name,b.name));
            main.post(()->{
                if(isDestroyed()||isFinishing())return;
                all.clear();all.addAll(found);filter();
                runBatch("read",new ArrayList<>(all));
            });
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
    void switchTab(int n){
        tab=n;filterMode=0;
        if(tab!=CHANNELS && order==3)order=0;
        for(int i=0;i<tabs.size();i++){
            TextView t=tabs.get(i);
            t.setTextColor(i==tab?WHITE:MUTED);
            t.setBackground(box(i==tab?GREEN:Color.TRANSPARENT,14));
            t.setSelected(i==tab);
        }
        TextView active=tabs.get(n);
        strip.post(()->strip.smoothScrollTo(Math.max(0,active.getLeft()-(strip.getWidth()-active.getWidth())/2),0));
        state.setVisibility(tab==CHANNELS?View.GONE:View.VISIBLE);
        enable.setVisibility(tab==CHANNELS?View.GONE:View.VISIBLE);
        filter();
        if(tab==CHANNELS&&!countsLoaded&&!busy)runBatch("scan",new ArrayList<>(all));
    }

    void sortRows(){
        // Keep apps without usage records at the end of both usage sorts.
        if(order==2){
            Collator c=Collator.getInstance(Locale.CHINA);
            visible.sort((a,b)->c.compare(a.name,b.name));
        }else visible.sort((a,b)->order==0?Long.compare(b.last,a.last):
                order==1?Long.compare(b.sent,a.sent):Integer.compare(b.count,a.count));
    }

    void filter(){
        selected.clear();visible.clear();
        String term=query.getText().toString().trim().toLowerCase(Locale.ROOT);
        for(Entry a:all){
            if(range!=0 && a.system!=(range==2))continue;
            if(filterMode!=0 && (!a.eligible(tab) || a.flags.charAt(tab)!=(filterMode==1?'1':'0')))continue;
            if(a.name.toLowerCase(Locale.ROOT).contains(term)||a.pkg.toLowerCase(Locale.ROOT).contains(term))
                visible.add(a);
        }
        sortRows();
        empty.setText(busy?"正在读取…":"没有匹配的应用");list.setSelection(0);update();
    }

    void update(){
        rows.notifyDataSetChanged();
        sorting.setText(SORT[order]+" ▾");state.setText(FILTER[filterMode]+" ▾");
        int available=0;
        for(Entry a:visible)if(a.eligible(tab))available++;
        if(!busy)status.setText("共 "+visible.size()+" 个    ·    可选 "+available+" 个    ·    已选 "+selected.size());
        if(!busy && !visible.isEmpty() && available==0 && tab!=CHANNELS)
            status.setText("暂无可修改项，请检查总开关、Root 或系统支持");
        boolean enabled=!busy&&!selected.isEmpty();
        enable.setEnabled(enabled);clear.setEnabled(enabled);
        enable.setBackground(box(enabled?GREEN:0xff849b95,16));
        clear.setBackground(box(enabled?RED:0xff849b95,16));
        enable.setText("批量开启");
        clear.setText(tab==CHANNELS?"清空所选通知类别":"批量关闭");
    }

    String detail(Entry a){
        if(order==0 && a.last>0)return android.text.format.DateUtils.getRelativeTimeSpanString(
                a.last,System.currentTimeMillis(),60000).toString();
        if(order==1 && a.sent>0)return "发送 "+a.sent+" 条  ·  日均 "+a.daily+" 条";
        if(order<2)return a.last<0?"统计不可用":"暂无发送记录";
        return "";
    }
    final class SelectionMark extends CheckBox {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path tick=new Path();

        SelectionMark(){
            super(MainActivity.this);
            setButtonDrawable((Drawable)null);
            setBackground(null);
            setClickable(false);
            setFocusable(false);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            tick.moveTo(-dp(4),0);
            tick.lineTo(-dp(1),dp(3));
            tick.lineTo(dp(5),-dp(3));
        }

        @Override protected void drawableStateChanged(){
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas){
            canvas.save();
            canvas.translate(getWidth()/2f,getHeight()/2f);
            paint.setStyle(isChecked()?Paint.Style.FILL:Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1)*1.5f);
            paint.setColor(isChecked()?GREEN:isEnabled()?0xffa3b6af:0xffdce5e1);
            canvas.drawCircle(0,0,dp(9),paint);
            if(isChecked()){
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(WHITE);
                paint.setStrokeWidth(dp(2));
                canvas.drawPath(tick,paint);
            }
            canvas.restore();
        }
    }

    class Rows extends BaseAdapter {
        public int getCount(){return visible.size();}
        public Object getItem(int i){return visible.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View recycled,ViewGroup parent){
            LinearLayout row=(LinearLayout)recycled;
            if(row==null){
                row=line(false);row.setPadding(0,dp(12),dp(12),dp(12));
                row.addView(new SelectionMark(),dp(44),dp(48));
                row.addView(new ImageView(MainActivity.this),dp(42),dp(42));
                LinearLayout desc=line(true);desc.setPadding(dp(10),0,dp(4),0);
                for(int n=0;n<3;n++){
                    TextView t=label("",n==0?16:12,n==0?INK:MUTED,n==0);
                    t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);
                    desc.addView(t,-1,-2);
                }
                row.addView(desc,lp(0,-2,1));row.addView(label("",12,GREEN,false),-2,-2);
                Switch toggle=new Switch(MainActivity.this);
                toggle.setFocusable(false);toggle.setMinHeight(dp(48));
                toggle.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},
                        new int[]{GREEN,0xff82948e}));
                toggle.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},
                        new int[]{0xff98d8c0,0xffdee5e3}));
                row.addView(toggle,-2,dp(48));
            }
            Entry a=visible.get(i);boolean chosen=selected.contains(a);
            row.setBackgroundColor(chosen?0xffeaf7f1:WHITE);
            ImageView iv=(ImageView)row.getChildAt(1);iv.setTag(a);
            Drawable image=cache.get(a.pkg);iv.setImageDrawable(image);
            if(image==null&&!icons.isShutdown())icons.execute(()->{
                if(cache.get(a.pkg)!=null){main.post(()->{if(iv.getTag()==a)iv.setImageDrawable(cache.get(a.pkg));});return;}
                try{
                    Drawable d=a.info.loadIcon(getPackageManager());cache.put(a.pkg,d);
                    main.post(()->{if(iv.getTag()==a)iv.setImageDrawable(d);});
                }catch(RuntimeException ignored){}
            });
            LinearLayout desc=(LinearLayout)row.getChildAt(2);
            ((TextView)desc.getChildAt(0)).setText(a.name);
            ((TextView)desc.getChildAt(1)).setText(a.pkg);
            TextView meta=(TextView)desc.getChildAt(2);
            meta.setText(detail(a));meta.setVisibility(meta.length()==0?View.GONE:View.VISIBLE);
            TextView note=(TextView)row.getChildAt(3);
            boolean eligible=a.eligible(tab);
            note.setText(tab==CHANNELS?(a.count<0?"未知":a.count+" 个"):
                    eligible?"":a.blocked(tab)&&a.flags.charAt(0)=='0'?"总开关已关":"未知");
            CheckBox check=(CheckBox)row.getChildAt(0);
            check.setContentDescription("选择"+a.name);check.setChecked(chosen);check.setEnabled(!busy&&eligible);
            Switch toggle=(Switch)row.getChildAt(4);
            toggle.setVisibility(tab!=CHANNELS&&eligible?View.VISIBLE:View.GONE);
            if(tab!=CHANNELS&&eligible){
                boolean on=a.flags.charAt(tab)=='1';
                toggle.setChecked(on);toggle.setEnabled(!busy);
                toggle.setContentDescription(a.name+" · "+TABS[tab]);
                toggle.setOnClickListener(v->{
                    toggle.setChecked(on);
                    if(!busy)confirm(!on,Collections.singletonList(a));
                });
            }
            return row;
        }
    }

    void confirm(boolean on,List<Entry> targets){
        if(targets.isEmpty()||busy)return;
        boolean reset=tab==CHANNELS;
        String verb=reset?"清空":on?"开启":"关闭";
        StringBuilder msg=new StringBuilder(reset?
                "将移除当前通知、全部通知渠道和渠道历史，并重置通知偏好。保留应用数据。\n\n操作不可撤销，可能漏收消息或交易提醒。":
                tab==0?(on?"允许这些应用发送通知。":"将禁止这些应用的全部通知，可能漏收重要提醒。"):
                "仅修改「"+TABS[tab]+"」，不会打开通知总开关。");
        for(Entry a:targets)if(a.system){msg.append("\n\n包含系统应用，可能影响系统提醒。");break;}
        for(Entry a:targets)msg.append("\n\n").append(a.name).append("\n").append(a.pkg);
        String op=reset?"reset":"set"+tab+(on?"1":"0");
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(verb+" "+targets.size()+" 个应用的「"+TABS[tab]+"」？")
                .setMessage(msg.toString()).setNegativeButton("取消",null)
                .setPositiveButton("确定"+verb,(d,i)->runBatch(op,targets)).create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(on?GREEN:RED);
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }

    static final class Report {
        int done,skipped,failed;
        StringBuilder problems=new StringBuilder();
        void failure(Entry a,String reason){
            failed++;
            if(failed<=20)problems.append("\n").append(a.name).append(" · ").append(reason);
            if(failed==21)problems.append("\n其余未确认项请刷新后查看。");
        }
        Runnable parse(Entry a,String reply,boolean channels){
            String[] fields=reply.split(" ");
            String code=fields[0];
            if(channels){
                if(code.equals("count")||code.equals("remaining")){
                    int count=Integer.parseInt(fields[1]);
                    if(code.equals("count"))done++;else failure(a,"仍有 "+count+" 个");
                    return ()->a.count=count;
                }
                if(code.equals("done")||code.equals("empty")){
                    if(code.equals("done"))done++;else skipped++;
                    return ()->{a.count=0;if(code.equals("done"))a.flags="??????";};
                }
            }else if(fields.length==6 && fields[1].matches("[01?]{6}")){
                String flags=fields[1];
                long last=Long.parseLong(fields[2]),sent=Long.parseLong(fields[3]),daily=Long.parseLong(fields[4]);
                if(code.equals("same"))skipped++;
                else if(code.equals("changedOK") || (code.equals("read")&&!flags.equals("??????")))done++;
                else failure(a,code.equals("blocked")?"总开关未开启":"未确认");
                return ()->{a.flags=flags;a.last=last;a.sent=sent;a.daily=daily;};
            }
            failure(a,code.equals("changed")?"应用已变更":"未确认");
            return ()->{if(channels)a.count=-1;else a.flags="??????";};
        }
    }

    void runBatch(String op,List<Entry> targets){
        boolean reset=op.equals("reset"), channels=reset||op.equals("scan");
        boolean apply=reset||op.startsWith("set");
        if(targets.isEmpty()){setBusy(false);filter();return;}
        setBusy(true);status.setText("等候 Root 授权…");
        io.execute(()->{
            Report report=new Report();
            int processed=0;
            java.lang.Process proc=null;
            ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
            try{
                String apk=getApplicationInfo().sourceDir;
                if(!apk.matches("/[a-zA-Z0-9._/+=~-]+"))throw new IOException();
                String cmd="CLASSPATH='"+apk+"' /system/bin/app_process /system/bin "
                        +NotificationWorker.class.getName()+" "+op+" "+android.os.Process.myUid()/100000;
                proc=new ProcessBuilder("su","-c",cmd).redirectErrorStream(true).start();
                final java.lang.Process child=proc;
                timer.schedule(child::destroyForcibly,120,TimeUnit.SECONDS);
                try(BufferedReader out=new BufferedReader(new InputStreamReader(proc.getInputStream(),"UTF-8"));
                    PrintWriter input=new PrintWriter(proc.getOutputStream(),true)){
                    for(Entry a:targets){
                        input.println(a.pkg+" "+a.info.uid);
                        String reply,prefix="NR "+a.pkg+" ";
                        do{reply=out.readLine();if(reply==null)throw new EOFException();}
                        while(!reply.startsWith(prefix));
                        Runnable change=report.parse(a,reply.substring(prefix.length()),channels);
                        int progress=++processed;
                        main.post(()->{
                            change.run();
                            if(progress%25==0||progress==targets.size()){
                                status.setText((apply?"正在修改 ":"正在读取 ")+progress+" / "+targets.size());
                                rows.notifyDataSetChanged();
                            }
                        });
                    }
                }
            }catch(Exception e){
                report.failed+=targets.size()-processed;
                report.problems.append("\n请检查 Root 授权和系统兼容性，再刷新确认。");
                for(int i=processed;i<targets.size();i++){
                    Entry a=targets.get(i);
                    main.post(()->{if(channels)a.count=-1;else a.flags="??????";});
                }
            }finally{
                timer.shutdownNow();
                if(proc!=null)proc.destroy();
            }
            main.post(()->{
                if(isDestroyed()||isFinishing())return;
                if(op.equals("scan"))countsLoaded=report.done>0;
                if(op.equals("read")&&report.done>0&&tab==CHANNELS&&!countsLoaded){
                    runBatch("scan",new ArrayList<>(all));
                    if(report.failed>0)Toast.makeText(this,report.failed+" 个应用未能读取开关",Toast.LENGTH_LONG).show();
                    return;
                }
                int first=list.getFirstVisiblePosition();
                int top=list.getChildCount()>0?list.getChildAt(0).getTop():0;
                setBusy(false);filter();
                if(apply)list.setSelectionFromTop(Math.max(0,Math.min(first,visible.size()-1)),top);
                if(apply||report.failed>0){
                    String summary=(reset?"已清空 ":apply?"已修改 ":"已读取 ")+report.done+" 个"
                            +(apply?(reset?"，原本为空 ":"，无需修改 ")+report.skipped+" 个":"")
                            +"，未确认 "+report.failed+" 个。"+report.problems;
                    new AlertDialog.Builder(this).setTitle(apply?TABS[tab]+" · 操作结果":channels?"通知类别读取结果":"开关读取结果")
                            .setMessage(summary).setPositiveButton("知道了",null).show();
                }
                if(reset && report.done+report.failed>0)runBatch("read",targets);
            });
        });
    }
    @Override protected void onDestroy(){
        icons.shutdownNow();io.shutdown();super.onDestroy();
    }
}
