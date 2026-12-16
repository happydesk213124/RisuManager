package com.termux.app;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.termux.R;
import com.termux.shared.termux.shell.command.runner.terminal.TermuxSession;
import com.termux.terminal.TerminalSession;
import static com.termux.shared.termux.TermuxConstants.*;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

final class RisuPanel {
    private static final int BG=0xff0c121b, CARD=0xff182230, INK=0xfff1f5fa,
        SOFT=0xffa9b9cb, MINT=0xff77e6c5, BLUE=0xffaabfff, DIM=0xff263548, RED=0xffffb3af;
    private static final String TS="@tailscale", POST="RisuPost";
    // @ cannot occur in a folder generated from a GitHub repository name.
    private static final String AC="ArchiveCenter2@local", AC_REPO="Flazer31/archive-center-2";
    private final TermuxActivity a;
    private final Favorites favorites;
    private final SharedPreferences prefs;
    private final ScrollView screen;
    private final LinearLayout body;
    private final ArrayList<Profile> list=new ArrayList<>();
    private final File kit;
    private final ManagerUpgrade upgrade;
    private String prev="", pending="";
    private boolean resumed;
    private final Set<String> ready=new HashSet<>();
    private final Set<String> probing=new HashSet<>();
    private final Set<Profile> checking=new HashSet<>();
    private final Set<Profile> changed=new HashSet<>();

    private void checkUpdates(boolean force){
        TermuxService s=a.getTermuxService();
        if(s==null)return;
        for(Profile p:list){
            if(p.recipe!=null || !p.installed() || checking.contains(p))continue;
            String job=s.risuActions.get(p.folder);
            if(job!=null && !"run".equals(job))continue;
            if(!force && p.update!=null && System.currentTimeMillis()-p.update.checked<900000)continue;
            checking.add(p);
            new Thread(()->{
                RisuUpdate result=RisuUpdate.check(p.repo,p.file(""),p.branch,p.folder.equals(POST),p.archive(),
                    new File(TERMUX_HOME_DIR_PATH+"/.risu-manager/"+p.folder+"/version"));
                a.runOnUiThread(()->{
                    checking.remove(p);
                    if(a.isDestroyed())return;
                    if(!changed.contains(p))p.update=result;
                    if(visible())render();
                });
            },"RisuUpdate").start();
        }
    }

    private void updateDialog(Profile p){
        RisuUpdate u=p.update;
        if(u==null || checking.contains(p)){toast("버전 확인 중입니다.");return;}
        AlertDialog.Builder box=new AlertDialog.Builder(a).setTitle(p.name+" · "+u.status)
            .setMessage((p.archive() && u.newer?"서버만 업데이트됩니다. 리수의 JS 플러그인도 별도로 확인하세요.\n\n":"")+
                (u.notes.isEmpty()?"GitHub에서 변경 내역을 확인하세요.":u.notes))
            .setNegativeButton("닫기",null)
            .setNeutralButton("GitHub",(d,i)->browse(u.link));
        TermuxService s=a.getTermuxService();
        if(s!=null && !s.risuJobs.containsKey(p.folder)){
            if(u.tag==null)box.setPositiveButton("다시 확인",(d,i)->{checkUpdates(true);render();});
            else if(u.newer || u.tag.isEmpty())
                box.setPositiveButton(u.newer?"업데이트 진행":"다시 빌드",(d,i)->{
                    if(p.update==u)launch(p,"update");else toast("변경된 버전 정보를 다시 확인하세요.");
                });
        }
        box.show();
    }

    // An allocated terminal is not proof that the HTTP listener is ready.
    private void checkPort(Profile p,TerminalSession session){
        if(!probing.add(p.folder))return;
        String host=p.host();
        new Thread(()->{
            boolean ok=false;
            try(Socket socket=new Socket()){
                if(!host.isEmpty()){
                    socket.connect(new InetSocketAddress(host,p.port),600);
                    ok=true;
                }
            }catch(IOException ignored){}
            boolean connected=ok;
            a.runOnUiThread(()->{
                probing.remove(p.folder);
                TermuxService s=a.getTermuxService();
                if(s==null || s.risuJobs.get(p.folder)!=session)return;
                boolean change=connected?ready.add(p.folder):ready.remove(p.folder);
                if(change && visible())render();
            });
        },"RisuProbe").start();
    }
    private final Runnable tick=new Runnable() {
        public void run() {
            if (!visible() || !resumed) return;
            TermuxService s=a.getTermuxService();
            if (s!=null) {
                for(Profile p:list) {
                    TerminalSession t=s.risuJobs.get(p.folder);
                    if(t!=null && "run".equals(s.risuActions.get(p.folder)) && !ready.contains(p.folder))checkPort(p,t);
                    if(t==null)ready.remove(p.folder);
                }
                String key=s.risuJobs.keySet().toString()+s.wakeHeld()+pending;
                if (!prev.equals(key) || !changed.isEmpty()){
                    for(Profile p:list)if(!s.risuJobs.containsKey(p.folder) && !checking.contains(p) && changed.remove(p))
                        p.update=null;
                    checkUpdates(false);
                    if(!prev.equals(key))render();
                }
                prev=key;
            }
            screen.postDelayed(this,1400);
        }
    };

    static final class Profile {
        final String folder,repo;
        String name,branch="";
        RisuUpdate update;
        JSONObject recipe;
        int port;
        Profile(String folder,String repo,int port) {
            this.folder=folder; this.repo=repo; this.port=port; this.name=folder;
        }
        File file(String path) { return new File(TERMUX_HOME_DIR_PATH+"/"+folder,path); }
        boolean archive(){return AC.equals(folder);}
        boolean installed() {
            if(recipe!=null)return true;
            if(archive())return file("current").isFile();
            return folder.equals(POST) ? file("current").isFile() :
                file("dist/index.html").isFile() && file("server/node/server.cjs").isFile();
        }
        String host() { return "127.0.0.1"; }
        String url() { return "http://"+host()+":"+port; }
    }

    RisuPanel(TermuxActivity activity) {
        a=activity;
        upgrade=new ManagerUpgrade(a,"Full",()->{if(visible())render();});
        kit=new File(a.getFilesDir(),"risu-kit");
        favorites=new Favorites(a);
        prefs=a.getSharedPreferences("risu",Context.MODE_PRIVATE);
        list.add(new Profile(POST,"skylight0331/RisuPost",6002));
        list.add(new Profile("PocketRisu","PocketRisu/PocketRisu",6001));
        list.add(new Profile("RisuBard","rpaddict/RisuBard",7777));
        try {
            JSONArray profiles=new JSONArray(prefs.getString("profiles","[]"));
            for(int i=0;i<profiles.length();i++) {
                JSONObject o=profiles.getJSONObject(i);
                Profile p=i<3?list.get(i):new Profile(o.getString("folder"),o.getString("repo"),0);
                p.port=o.getInt("port"); p.name=o.getString("name");
                if(i>=3) {
                    p.branch=o.optString("branch","");
                    if(Recipes.custom(p.folder))p.recipe=o.optJSONObject("recipe");
                    list.add(p);
                }
            }
        } catch(JSONException e) { toast("저장한 프로필을 읽을 수 없습니다."); }
        // The first three slots belong to the original built-ins. Keep all old custom profiles.
        Profile ac=null;
        Set<Integer> used=new HashSet<>();
        for(Profile p:list){
            if(p.archive())ac=p; else used.add(p.port);
        }
        if(ac==null){
            ac=new Profile(AC,AC_REPO,28190);
            ac.name="Archive Center 2";
        }else list.remove(ac);
        while(used.contains(ac.port))ac.port=ac.port==65535?1024:ac.port+1;
        list.add(3,ac);
        screen=new ScrollView(a);
        screen.setBackgroundColor(BG); screen.setClickable(true);
        screen.setFocusableInTouchMode(true);
        body=column(); body.setPadding(dp(17),dp(20),dp(17),dp(28));
        screen.addView(body);
        RelativeLayout root=a.findViewById(R.id.activity_termux_root_relative_layout);
        root.addView(screen,new RelativeLayout.LayoutParams(-1,-1));
        screen.setVisibility(View.GONE);
    }

    void save() {
        JSONArray profiles=new JSONArray();
        for(Profile p:list) {
            try { profiles.put(new JSONObject().put("folder",p.folder).put("repo",p.repo)
                .put("name",p.name).put("port",p.port).put("branch",p.branch).put("recipe",p.recipe)); }
            catch(JSONException e) { throw new IllegalStateException(e); }
        }
        prefs.edit().putString("profiles",profiles.toString()).apply();
        render();
    }
    void pause(){ resumed=false; screen.removeCallbacks(tick); }
    void resume(){ resumed=true; if(visible()) show(); }
    boolean visible(){return screen.getVisibility()==View.VISIBLE;}
    void show(){
        upgrade.check(false);
        screen.setVisibility(View.VISIBLE); screen.requestFocus();
        screen.post(()->((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE))
            .hideSoftInputFromWindow(screen.getWindowToken(),0));
        screen.removeCallbacks(tick); prev=""; tick.run();
    }
    void shell(){
        TermuxService s=a.getTermuxService();
        if(s==null)return;
        for(TermuxSession job:s.getTermuxSessions()){
            TerminalSession t=job.getTerminalSession();
            if(t.isRunning()&&!s.risuJobs.containsValue(t)){
                terminal(t);return;
            }
        }
        terminal(null);
        a.getTermuxTerminalSessionClient().addNewSession(false,null);
    }
    void terminal(TerminalSession t){
        screen.setVisibility(View.GONE); screen.removeCallbacks(tick);
        if(t!=null) a.getTermuxTerminalSessionClient().setCurrentSession(t);
        a.getTerminalView().requestFocus();
    }
    int dp(int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    void toast(String msg){ a.showToast(msg,true); }
    LinearLayout column(){LinearLayout l=new LinearLayout(a); l.setOrientation(LinearLayout.VERTICAL); return l;}
    LinearLayout row(LinearLayout parent){
        LinearLayout l=new LinearLayout(a); l.setGravity(Gravity.CENTER_VERTICAL); parent.addView(l); return l;
    }
    void surface(View v,int color,int radius){
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); v.setBackground(d);
    }
    LinearLayout card(){
        LinearLayout c=column(); surface(c,CARD,18); c.setPadding(dp(15),dp(11),dp(15),dp(14));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.bottomMargin=dp(12); body.addView(c,lp);return c;
    }
    TextView label(LinearLayout parent,String value,int size,int color,boolean grow) {
        TextView v=new TextView(a); v.setText(value); v.setTextSize(size); v.setTextColor(color);
        v.setPadding(0,dp(4),0,dp(4)); if(size>=17) v.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(v,new LinearLayout.LayoutParams(grow?0:-2,-2,grow?1:0)); return v;
    }
    void button(LinearLayout parent,String title,int bg,Runnable onTap,boolean grow){
        TextView v=new TextView(a); v.setText(title); v.setGravity(Gravity.CENTER);
        v.setTextColor(bg==MINT||bg==BLUE?BG:INK); v.setTextSize(14); v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(dp(9),dp(9),dp(9),dp(9)); v.setMinHeight(dp(44)); surface(v,bg,12);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(grow?0:-2,-2,grow?1:0);
        lp.topMargin=dp(5); if(parent.getChildCount()>0)lp.leftMargin=dp(7);
        parent.addView(v,lp); v.setOnClickListener(view->onTap.run());
    }
    void render(){
        TermuxService s=a.getTermuxService(); if(s==null)return;
        body.removeAllViews();
        LinearLayout head=row(body);
        label(head,"Risu Manager",25,INK,true);
        button(head,">_  Termux",DIM,this::shell,false);
        label(body,"v"+com.termux.BuildConfig.VERSION_NAME+"   /   "+s.risuJobs.size()+"개 작업 중   /   절전 방지 "+(s.wakeHeld()?"켜짐":"꺼짐"),13,SOFT,false);
        LinearLayout tools=row(body);
        button(tools,upgrade.title(),upgrade.available()?BLUE:DIM,upgrade::dialog,true);
        button(tools,"＋ 고급 프로필",DIM,()->recipe(null),true);
        LinearLayout top=row(body);
        label(top,"내 서버",19,INK,true);
        button(top,checking.isEmpty()?"버전 확인":"확인 중",DIM,()->{checkUpdates(true);render();},false);
        button(top,"＋ 프로필 추가",MINT,()->edit(null),false);
        top.setPadding(0,dp(10),0,dp(12));
        tailscaleCard(s);
        // Keep the saved built-in slots untouched when reordering cards.
        List<Profile> cards=new ArrayList<>(list);
        cards.sort(Comparator.comparing(p->!favorites.has(p.folder)));
        for(Profile p:cards) {
            TerminalSession t=s.risuJobs.get(p.folder);
            boolean busy=t!=null, running="run".equals(s.risuActions.get(p.folder)), installed=p.installed();
            LinearLayout c=card(), h=row(c);
            label(h,p.name,19,INK,true);
            String status=pending.equals(p.folder)?"준비 중":busy?(running?(ready.contains(p.folder)?"실행 중":"시작 중"):"작업 중"):installed?"중지됨":"미설치";
            label(h,"●  "+status,13,busy?MINT:SOFT,false);
            favorites.button(h,p.folder,p.name,this::render);
            LinearLayout details=c;
            if(p.archive() && (installed || p.file("data").isDirectory() || running)){
                LinearLayout info=row(c);
                details=column();
                info.addView(details,new LinearLayout.LayoutParams(0,-2,2));
                boolean stopping=s.risuJobs.containsKey(ArchiveControls.ID);
                button(info,stopping?"종료 중…":"강제 중지",0xff683539,()->{
                    if(stopping || !pending.isEmpty() || (busy && !running)){toast("진행 중인 작업을 기다려 주세요.");return;}
                    ArchiveControls.confirm(a,()->{
                        Profile task=new Profile(ArchiveControls.ID,AC_REPO,p.port);
                        task.name="아카센";
                        prepare(task,ArchiveControls.ACTION);
                    });
                },true);
            }
            label(details,"로컬"+"  ·  "+p.port+"   /   "+version(p),13,SOFT,false);
            if(!p.branch.isEmpty())label(details,"브랜치  "+p.branch,13,SOFT,false);
            boolean newer=p.update!=null && p.update.newer;
            if(p.recipe==null && installed && (!busy || running)){
                String summary=checking.contains(p)?"버전 확인 중…":p.update==null?"버전 확인 필요":p.update.status+"  ›";
                label(details,summary,14,newer?MINT:SOFT,false).setOnClickListener(v->updateDialog(p));
            }
            String last=prefs.getString("last."+p.folder,"");
            if(!busy && !last.isEmpty() && !last.endsWith("· 0") && !last.endsWith("· 130"))
                label(details,"최근 종료 코드  "+last+"   ·   터미널 로그 확인",12,RED,false);
            LinearLayout buttons=row(c);
            if(busy) {
                if(running && ready.contains(p.folder)) button(buttons,p.archive()?"연결":"접속",MINT,()->{
                    if(p.archive())archiveHelp(p);else open(p);
                },true);
                button(buttons,"로그",DIM,()->terminal(t),true);
                if(running) button(buttons,"중지",DIM,()->t.write("\003"),true);
            } else if(p.recipe!=null){
                if(!p.recipe.optString("install").isEmpty())button(buttons,"설치",BLUE,()->launch(p,"install"),true);
                button(buttons,"실행",MINT,()->launch(p,"run"),true);
                if(!p.recipe.optString("update").isEmpty())button(buttons,"업데이트",DIM,()->launch(p,"update"),true);
                button(buttons,"설정",DIM,()->recipe(p),true);
            } else {
                button(buttons,installed?"실행":"설치",installed?MINT:BLUE,()->launch(p,installed?"run":"install"),true);
                if(installed) button(buttons,newer?"업데이트":"버전 정보",newer?BLUE:DIM,()->updateDialog(p),true);
                button(buttons,"설정",DIM,()->edit(p),true);
            }
            if(running && ready.contains(p.folder)) {
                TerminalSession share=s.risuJobs.get("@https/"+p.folder);
                if(share!=null) {
                    LinearLayout https=row(c);
                    button(https,"HTTPS 로그 · 주소",DIM,()->terminal(share),true);
                    button(https,"HTTPS 닫기",DIM,()->share.write("\003"),true);
                } else if("ts-run".equals(s.risuActions.get(TS))) {
                    button(row(c),"HTTPS 열기",BLUE,()->share(p),true);
                }
                TextView url=label(c,p.url()+"   복사",13,BLUE,false);
                url.setOnClickListener(v->{((android.content.ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("주소",p.url()));toast("접속 주소를 복사했습니다.");});
            }
        }
        label(body,"터미널에서 왼쪽 서랍의 ‘서버 관리’를 누르면 돌아옵니다.",12,SOFT,false);
    }

    String version(Profile p){
        if(p.recipe!=null)return "고급 프로필";
        if(p.archive())return p.installed()?"v"+RisuUpdate.read(p.file("current")):"아카센 · ARM64";
        if(!p.folder.equals(POST) && !p.file("").isDirectory())return p.repo;
        File f=p.folder.equals(POST)?p.file("current"):new File(TERMUX_HOME_DIR_PATH+"/.risu-manager/"+p.folder+"/version");
        try(BufferedReader r=new BufferedReader(new FileReader(f))) {
            String value=r.readLine();
            if(value==null)return "버전 확인 필요";
            return p.folder.equals(POST)?value.replace("-apk"," · 공식 APK"):value.split(" ")[0];
        }
        catch(IOException e){return p.folder.equals(POST)?"공식 APK":p.repo;}
    }
    void tailscaleCard(TermuxService s) {
        LinearLayout net=card();
        LinearLayout h=row(net);
        label(h,"Tailscale",17,INK,true);
        TerminalSession daemon=s.risuJobs.get(TS);
        TerminalSession login=s.risuJobs.get("@login");
        boolean installed=new File(TERMUX_PREFIX_DIR_PATH+"/bin/tailscaled-start").canExecute()
            ||new File(TERMUX_HOME_DIR_PATH+"/bin/tailscaled-start").canExecute();
        boolean active="ts-run".equals(s.risuActions.get(TS));
        label(h,active?"세션 실행 중":daemon!=null?"설치 중":installed?"설치됨":"미설치",13,active?MINT:SOFT,false);
        LinearLayout controls=row(net);
        if(daemon!=null) {
            button(controls,"콘솔",DIM,()->terminal(daemon),true);
            if(active) {
                button(controls,login==null?"로그인":"인증 로그",DIM,()->{
                    if(login!=null)terminal(login);
                    else tsJob("@login","ts-login","Tailscale 로그인",0);
                },true);
                button(controls,"중지",DIM,()->daemon.write("\003"),true);
            }
        } else if(installed) {
            button(controls,"Termux에서 실행",MINT,()->tsJob(TS,"ts-run","Tailscale",0),true);
        } else {
            button(controls,"Termux에 설치",BLUE,()->new AlertDialog.Builder(a)
                .setTitle("Tailscale CLI 설치")
                .setMessage("Android 11 이상 ARM64용 bropines/tailscale-termux-cli v1.106.5 커뮤니티 패키지를 설치합니다. 설치 과정에서 데몬이 자동 시작될 수 있습니다.")
                .setPositiveButton("설치",(d,i)->tsJob(TS,"ts-install","Tailscale 설치",0))
                .setNegativeButton("취소",null).show(),true);
        }
    }

    void archiveHelp(Profile p){
        String version=RisuUpdate.read(p.file("current"));
        ArchiveControls.connection(a,version,p.url(),this::browse,()->ArchiveToken.local(a,TERMUX_HOME_DIR_PATH));
    }

    void share(Profile p) {
        if(p.folder.equals(POST)&&p.file("save/__password").length()==0){
            toast("먼저 접속을 눌러 RisuPost 비밀번호를 설정하세요.");return;
        }
        new AlertDialog.Builder(a).setTitle(p.name+" HTTPS 열기")
            .setMessage(p.archive()?"Tailscale 접근 권한이 있는 기기에 아카센을 공유합니다. 먼저 아카센의 접속 토큰 확인을 켜세요. PC에서 직접 연결할 때 HTTPS 로그의 주소를 사용하세요.":
                "Tailscale에서 접근 권한이 있는 기기에 이 서버를 공유합니다. 서버 비밀번호를 먼저 설정하세요. 접속 주소는 HTTPS 로그에 표시됩니다.")
            .setPositiveButton("열기",(d,w)->tsJob("@https/"+p.folder,"ts-serve",p.name+" HTTPS",p.port))
            .setNegativeButton("취소",null).show();
    }

    void tsJob(String id,String action,String label,int port){
        TermuxService s=a.getTermuxService();
        if(s==null || s.risuJobs.containsKey(id) || !pending.isEmpty())return;
        if(action.equals("ts-install") && Build.VERSION.SDK_INT<30){
            toast("이 Tailscale 패키지는 Android 11 이상이 필요합니다.");return;
        }
        if(action.equals("ts-install") && packageBusy(s)){
            toast("기존 설치 작업이 끝난 후 다시 시도하세요.");return;
        }
        if(action.equals("ts-serve") && (!"ts-run".equals(s.risuActions.get(TS))
            || !"run".equals(s.risuActions.get(id.substring(7))))){toast("서버와 Tailscale을 먼저 실행하세요.");return;}
        Profile task=new Profile(id,"",port);
        task.name=label;
        prepare(task,action);
    }

    boolean packageBusy(TermuxService s) {
        for(String job:s.risuActions.values())
            if(job.equals("install")||job.equals("update")||job.equals("ts-install"))return true;
        return false;
    }

    void browse(String url){
        try {a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(ActivityNotFoundException e){toast("브라우저를 찾지 못했습니다.");}
    }
    void open(Profile p) {
        browse(p.url());
    }
    EditText field(LinearLayout parent,String hint,String value){
        EditText e=new EditText(a); e.setSingleLine(true); e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); e.setHint(hint); e.setText(value);
        parent.addView(e,new LinearLayout.LayoutParams(-1,-2)); return e;
    }
    static String repo(String raw){
        return raw.trim().replaceFirst("^https://github\\.com/","").replaceFirst("/+$","")
            .replaceFirst("\\.git$","");
    }
    String unique(String base){
        String name=base;
        for(int i=2;;i++){
            boolean found=false;
            for(Profile p:list) if(p.folder.equalsIgnoreCase(name)) found=true;
            if(!found)return name;
            name=base+"-"+i;
        }
    }
    void recipe(Profile old){
        Set<Integer> ports=new HashSet<>();
        for(Profile p:list)if(p!=old)ports.add(p.port);
        int next=6003;while(ports.contains(next))next++;
        Recipes.edit(a,old==null?new JSONObject():old.recipe,next,new Recipes.Owner(){
            public boolean taken(int port){return ports.contains(port);}
            public void remove(){favorites.remove(old.folder);list.remove(old);RisuPanel.this.save();}
            public void save(JSONObject data){
                int port=data.optInt("port");
                Profile item=old==null?new Profile(Recipes.folder(),"@recipe",port):old;
                item.port=port;item.name=data.optString("name");item.recipe=data;
                if(old==null)list.add(item);
                RisuPanel.this.save();
                if(old==null)screen.post(()->screen.fullScroll(View.FOCUS_DOWN));
            }
        });
    }
    void edit(Profile p){
        boolean adding=p==null;
        LinearLayout box=column(); box.setPadding(dp(22),dp(6),dp(22),dp(5));
        ScrollView scroll=new ScrollView(a); scroll.addView(box);
        EditText source=field(box,"GitHub 주소 또는 소유자/저장소",adding?"":p.repo);
        source.setEnabled(adding);
        EditText branch=adding?field(box,"브랜치 (선택 · 비우면 기본 브랜치)",""):null;
        EditText name=field(box,"프로필 이름",adding?"":p.name);
        int next=6003;
        Set<Integer> ports=new HashSet<>();
        for(Profile x:list) if(x!=p)ports.add(x.port);
        while(ports.contains(next)) next++;
        EditText port=field(box,"포트",String.valueOf(adding?next:p.port));
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        TextView detail=new TextView(a); detail.setPadding(0,dp(7),0,dp(9));
        box.addView(detail);
        if(adding){
            detail.setText("PocketRisu 호환 포크 주소를 붙여 넣으세요. 설치 시 저장소의 빌드 스크립트가 실행됩니다.");
            source.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int i,int n,int m){}
                public void onTextChanged(CharSequence s,int i,int n,int m){}
                public void afterTextChanged(Editable e){
                    String[] pair=repo(e.toString()).split("/");
                    if(pair.length==2){
                        String id=unique(pair[1]);
                        name.setHint(id); detail.setText("저장 위치  ~/"+id+"\n신뢰하는 포크만 설치하세요.");
                    }
                }
            });
        } else {
            detail.setText("저장 위치  ~/"+p.folder+(p.folder.equals(POST)||p.archive()?"":"\n브랜치  "+(p.branch.isEmpty()?"기본 브랜치":p.branch))+"\n업데이트할 때 자동으로 백업하지 않습니다.");
        }
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(adding?"프로필 추가":"서버 설정")
            .setView(scroll).setPositiveButton(adding?"추가":"저장",null).setNegativeButton("취소",null);
        if(!adding && list.indexOf(p)>=4)b.setNeutralButton("목록에서 제거",(d,i)->{
            favorites.remove(p.folder);list.remove(p); save(); toast("설치 폴더와 데이터는 그대로 남아 있습니다.");
        });
        AlertDialog dialog=b.create();
        if(adding){
            Button advanced=new Button(a);advanced.setText("고급 설정 · 명령 / JSON");box.addView(advanced);
            advanced.setOnClickListener(v->{dialog.dismiss();recipe(null);});
        }
        if(!adding){
            if(p.archive())ArchiveControls.addGuide(a,box,RisuUpdate.read(p.file("current")),p.url(),this::browse,()->ArchiveToken.local(a,TERMUX_HOME_DIR_PATH));
            Button backup=new Button(a); backup.setText("백업 관리"); box.addView(backup);
            backup.setOnClickListener(v->{dialog.dismiss();manageBackups(p);});
        }
        if(!adding && p.file("").isDirectory()){
            Button reset=new Button(a);
            reset.setText("폴더 완전삭제 (완전초기화)");
            reset.setTextColor(0xffc62f39);
            box.addView(reset);
            reset.setOnClickListener(v->confirmReset(p,dialog));
        }
        bindForm(dialog,p,source,branch,name,port,ports);
    }

    void manageBackups(Profile p){
        TermuxService service=a.getTermuxService();
        if(service==null || service.risuJobs.containsKey(p.folder) || !pending.isEmpty()){
            toast("서버를 중지하고 진행 중인 작업이 끝난 후 다시 열어 주세요.");return;
        }
        File dir=new File(TERMUX_HOME_DIR_PATH+"/.risu-manager/"+p.folder);
        File[] files=dir.listFiles(f->f.isFile() && f.getName().matches("(auto-)?[0-9]{8}-[0-9]{6}(-[0-9]{9})?[.]tar"));
        if(files==null)files=new File[0];
        Arrays.sort(files,(x,y)->Long.compare(y.lastModified(),x.lastModified()));
        LinearLayout box=column(); box.setPadding(dp(22),dp(8),dp(22),dp(8));
        ScrollView scroll=new ScrollView(a); scroll.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(p.name+" · 백업 관리")
            .setView(scroll).setNegativeButton("닫기",null).create();
        boolean installed=p.installed();
        TextView info=new TextView(a);
        info.setText((installed?"앱을 삭제하면 백업도 사라집니다.":"서버를 설치한 후 백업을 불러올 수 있습니다.")+
            "\n~/.risu-manager/"+p.folder+"/");
        box.addView(info);
        Button create=new Button(a); create.setText("새 백업 저장"); create.setEnabled(installed); box.addView(create);
        create.setOnClickListener(v->{dialog.dismiss();launch(p,"backup");});
        TextView count=new TextView(a); count.setPadding(0,dp(12),0,dp(4));
        count.setText(files.length==0?"저장된 백업이 없습니다.":"저장된 백업 "+files.length+"개 · 최신순");box.addView(count);
        for(File file:files){
            String name=file.getName();
            String title=android.text.format.DateFormat.format("yyyy-MM-dd HH:mm:ss",file.lastModified())+
                "  ·  "+android.text.format.Formatter.formatFileSize(a,file.length());
            TextView item=new TextView(a);item.setPadding(0,dp(12),0,dp(4));item.setText(title+"\n"+name);box.addView(item);
            LinearLayout row=new LinearLayout(a);box.addView(row);
            Button restore=new Button(a);restore.setText("불러오기");restore.setEnabled(installed);
            Button delete=new Button(a);delete.setText("삭제");delete.setTextColor(0xffc62f39);
            row.addView(restore,new LinearLayout.LayoutParams(0,-2,2));
            row.addView(delete,new LinearLayout.LayoutParams(0,-2,1));
            restore.setOnClickListener(v->confirmBackup(p,dialog,name,true));
            delete.setOnClickListener(v->confirmBackup(p,dialog,name,false));
        }
        dialog.show();
    }

    void confirmBackup(Profile p,AlertDialog dialog,String name,boolean restore){
        AlertDialog confirm=new AlertDialog.Builder(a)
            .setTitle(restore?"백업을 불러올까요?":"정말로 백업을 삭제하시겠습니까?")
            .setMessage(p.name+"\n"+name+"\n\n"+(restore?
                "백업에 포함된 폴더의 현재 데이터를 교체합니다. 이후 변경된 채팅과 설정은 사라집니다. 현재 데이터가 필요하면 먼저 새 백업을 저장하세요.":
                "선택한 백업 한 개만 삭제합니다. 삭제한 백업은 복구할 수 없습니다."))
            .setNegativeButton("취소",null)
            .setPositiveButton(restore?"불러오기":"삭제",(d,i)->{
                dialog.dismiss();launch(p,(restore?"restore:":"delete:")+name);
            }).show();
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xffc62f39);
    }

    void confirmReset(Profile p,AlertDialog settings){
        AlertDialog confirm=new AlertDialog.Builder(a)
            .setTitle("정말로 삭제하시겠습니까?")
            .setMessage(p.name+"\n~/"+p.folder+"\n\n이 폴더 안의 설치 파일, 채팅, 캐릭터, 이미지, 설정과 내부 백업이 모두 삭제됩니다. 되돌릴 수 없습니다.\n\n프로필과 폴더 밖의 백업은 유지됩니다.")
            .setNegativeButton("취소",null)
            .setPositiveButton("완전삭제",(d,i)->{
                settings.dismiss();
                launch(p,"reset");
            }).create();
        confirm.show();
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xffc62f39);
        confirm.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }
    void bindForm(AlertDialog dialog,Profile p,EditText source,EditText branch,EditText name,EditText port,Set<Integer> ports){
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String path=repo(source.getText().toString());
            if(!path.matches("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}")){
                source.setError("github.com 저장소 주소를 입력하세요.");return;
            }
            int n;
            try{n=Integer.parseInt(port.getText().toString());}catch(NumberFormatException e){n=0;}
            if(n<1024||n>65535||ports.contains(n)){port.setError("1024~65535 중 비어 있는 포트를 선택하세요.");return;}
            Profile item=p==null?new Profile(unique(path.split("/")[1]),path,n):p;
            if(branch!=null){
                String ref=branch.getText().toString().trim();
                if(!ref.isEmpty() && (ref.startsWith("-") || ref.equals("HEAD") || ref.endsWith(".")
                    || ref.contains("..") || ref.contains("@{") || ref.contains("\\")
                    || ref.matches(".*[\\p{Cntrl} ~^:?*\\[].*")
                    || ref.startsWith("/") || ref.endsWith("/") || ref.contains("//")
                    || ref.startsWith(".") || ref.contains("/.") || ref.endsWith(".lock") || ref.contains(".lock/"))){
                    branch.setError("브랜치 이름만 입력하세요. 예: dev 또는 feature/chat");return;
                }
                item.branch=ref;
            }
            String title=name.getText().toString().trim();
            item.name=title.isEmpty()?item.folder:title;
            item.port=n;
            if(p==null)list.add(item);
            save(); dialog.dismiss();
            if(p==null)screen.post(()->screen.fullScroll(View.FOCUS_DOWN));
        });
    }

    void launch(Profile p,String action){
        TermuxService s=a.getTermuxService();
        if(s==null||s.risuJobs.containsKey(p.folder)||!pending.isEmpty()||(p.archive()&&s.risuJobs.containsKey(ArchiveControls.ID))){toast("작업을 준비하고 있습니다.");return;}
        if(action.equals("reset") && s.risuJobs.containsKey("@https/"+p.folder)){
            toast("HTTPS 공유를 먼저 닫아 주세요.");return;
        }
        if(!action.equals("run") && packageBusy(s)){
            toast("설치 또는 업데이트 작업이 끝난 후 다시 시도하세요.");return;
        }
        if(p.recipe!=null){
            Recipes.confirm(a,p.recipe,action,()->prepare(p,action));
        }else if(action.equals("install")&&p.archive()){
            new AlertDialog.Builder(a).setTitle("Archive Center 2 설치")
                .setMessage("GitHub 공식 ARM64 패키지와 MariaDB를 설치합니다.\n\n기억과 설정은 이 프로필 전용 폴더에 저장합니다. 기존 외부 설치 데이터는 자동으로 옮기지 않습니다.\n\n리수에 JS 플러그인도 별도로 등록하세요.")
                .setPositiveButton("설치",(d,w)->prepare(p,action)).setNegativeButton("취소",null).show();
        }else if(action.equals("install")&&!p.folder.equals(POST)){
            new AlertDialog.Builder(a).setTitle(p.name+" 설치")
                .setMessage("github.com/"+p.repo+"\n브랜치  "+(p.branch.isEmpty()?"기본 브랜치":p.branch)+"\n\n처음 설치할 때 Termux 기본 패키지를 업데이트합니다. 이 저장소의 설치 스크립트를 Termux 권한으로 실행합니다. 신뢰하는 저장소인지 확인하세요.")
                .setPositiveButton("설치",(d,w)->prepare(p,action)).setNegativeButton("취소",null).show();
        } else prepare(p,action);
    }
    void copyAsset(String path,String dest) throws IOException {
        File f=new File(kit,dest),tmp=new File(kit,dest+".part");
        try(InputStream in=a.getAssets().open("risu/"+path); FileOutputStream out=new FileOutputStream(tmp)){
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))!=-1)out.write(buf,0,n);
        }
        if(!tmp.renameTo(f))throw new IOException("파일 준비 실패 "+dest);
    }
    void prepare(Profile p,String action){
        pending=p.folder;render();
        new Thread(()->{
            try {
                if(!kit.isDirectory()&&!kit.mkdirs())throw new IOException("작업 폴더를 만들 수 없습니다.");
                copyAsset("tailscale.sh","tailscale.sh");
                copyAsset("manage.sh","manage.sh");copyAsset("bind.cjs","bind.cjs");
                a.runOnUiThread(()->start(p,action));
            }catch(IOException e){a.runOnUiThread(()->{pending="";toast(e.getMessage());render();});}
        },"RisuAssets").start();
    }
    void start(Profile p,String action){
        pending="";
        TermuxService s=a.getTermuxService();
        if(s==null||a.isDestroyed()||s.risuJobs.containsKey(p.folder))return;
        String host=p.host();
        String[] args=action.startsWith("ts-")
            ? new String[]{kit+"/tailscale.sh",action,String.valueOf(p.port)}
            : new String[]{kit+"/manage.sh",action,p.folder,p.repo,String.valueOf(p.port),host,kit.toString(),
                a.getApplicationInfo().sourceDir,Build.SUPPORTED_ABIS[0],p.branch,
                action.equals("update")&&p.update!=null?p.update.tag:"",
                p.recipe==null?"":p.recipe.optString(action),p.recipe==null?"":p.recipe.optString("stop")};
        TermuxSession job=s.createTermuxSession(TERMUX_PREFIX_DIR_PATH+"/bin/bash",args,null,
            TERMUX_HOME_DIR_PATH,false,p.name+" · "+action);
        if(job==null){toast("세션을 시작할 수 없습니다.");return;}
        TerminalSession session=job.getTerminalSession();
        ready.remove(p.folder);
        if(action.equals("install") || action.equals("update") || action.equals("reset"))changed.add(p);
        s.trackRisu(p.folder,action,session);
        a.getTermuxTerminalSessionClient().setCurrentSession(session);
        if(!action.equals("run"))terminal(session);
        else {show();render();}
    }
}

