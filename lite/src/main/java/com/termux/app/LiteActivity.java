package com.termux.app;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import android.util.Base64;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.*;
import org.json.*;

public class LiteActivity extends Activity {
    static final String PERM="com.termux.permission.RUN_COMMAND", CMD="com.termux.RUN_COMMAND";
    static final String SETUP="mkdir -p ~/.termux && touch ~/.termux/termux.properties && sed -i '/^[[:space:]]*allow-external-apps[[:space:]]*=/d' ~/.termux/termux.properties && echo -e '\\nallow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings";
    static final String TS="@tailscale", AC="ArchiveCenter2@local", POST="RisuPost";
    final Map<String,JSONObject> profiles=new LinkedHashMap<>();
    final Map<String,String> jobs=new HashMap<>(), versions=new HashMap<>();
    final Map<String,RisuUpdate> updates=new HashMap<>();
    final Handler handler=new Handler(Looper.getMainLooper());
    ManagerUpgrade upgrade;
    Favorites favorites;
    LinearLayout list;
    boolean ready,forceCheck;
    final Map<String,String> links=new HashMap<>();
    final Set<String> online=new HashSet<>();
    String lastSnapshot="";
    final Runnable poll=this::refresh;
    void schedule(long ms){
        handler.removeCallbacks(poll);
        if(foreground)handler.postDelayed(poll,ms);
    }
    String status="Termux 연결 설정";
    void add(String id,String name,String repo,int port){
        try{profiles.put(id,new JSONObject().put("name",name).put("repo",repo).put("port",port));}
        catch(JSONException e){throw new IllegalStateException(e);}
    }
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        favorites=new Favorites(this);
        add("PocketRisu","PocketRisu","PocketRisu/PocketRisu",6001);
        add(POST,POST,"skylight0331/RisuPost",6002);
        add("RisuBard","RisuBard","rpaddict/RisuBard",7777);
        add(AC,"아카센","Flazer31/archive-center-2",28190);
        try{
            JSONObject data=new JSONObject(getPreferences(0).getString("profiles","{}"));
            Iterator<String> keys=data.keys();
            while(keys.hasNext()){String id=keys.next();profiles.put(id,data.getJSONObject(id));}
        }catch(JSONException e){toast("프로필을 읽지 못했습니다.");}
        ScrollView scroll=new ScrollView(this);
        scroll.setBackgroundColor(0xff0d1719);
        list=new LinearLayout(this);list.setOrientation(1);list.setPadding(dp(14),dp(20),dp(14),dp(32));
        scroll.addView(list);setContentView(scroll);
        LiteResult.current=new WeakReference<>(this);
        upgrade=new ManagerUpgrade(this,"Lite",this::render);
        upgrade.check(false);render();
    }
    @Override protected void onResume(){super.onResume();foreground=true;upgrade.check(false);refresh();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);super.onDestroy();}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    void open(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){toast(url);}}
    void terminal(){
        Intent i=getPackageManager().getLaunchIntentForPackage("com.termux");
        if(i==null)open("https://github.com/termux/termux-app/releases");
        else startActivity(i);
    }
    void setup(){
        new AlertDialog.Builder(this).setTitle("기존 Termux 연결")
            .setMessage("1. Termux를 한 번 실행하세요.\n2. 아래 명령을 복사해 Termux에 붙여넣고 실행하세요.\n3. Lite에서 권한을 허용한 뒤 새로고침하세요.\n\n명령 실행 권한을 받은 앱은 Termux의 모든 파일에 접근할 수 있습니다. 신뢰하는 앱만 허용하세요.\n\n"+SETUP)
            .setNeutralButton("명령 복사",(d,i)->{
                ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Termux",SETUP));toast("Termux에서 붙여넣고 실행하세요.");
            }).setPositiveButton("권한 요청",(d,i)->{
                if(checkSelfPermission(PERM)==0)refresh();
                else requestPermissions(new String[]{PERM},1);
            }).setNegativeButton("닫기",null).show();
    }
    String asset(String path,boolean encode)throws IOException{
        try(InputStream in=getAssets().open("risu/"+path);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1)out.write(buf,0,n);
            byte[] data=out.toString("UTF-8").replace("\r","").getBytes("UTF-8");
            return encode?Base64.encodeToString(data,Base64.NO_WRAP):new String(data,"UTF-8");
        }
    }
    void refresh(){
        if(checkSelfPermission(PERM)!=0){ready=false;status="Termux 권한 필요";render();return;}
        List<String> ids=new ArrayList<>(Arrays.asList("status",TS,"@login",ArchiveControls.ID));
        for(String id:profiles.keySet()){ids.add(id+":"+profiles.get(id).optInt("port"));ids.add("@https-"+id);}
        handler.removeCallbacks(poll);
        send(true,ids.toArray(new String[0]));
    }
    // Keep requests visible until Termux reports the new session state.
    final Map<String,String> waiting=new HashMap<>();
    final Map<String,Runnable> timeouts=new HashMap<>();
    long fastUntil;
    void clearRequest(String id){
        waiting.remove(id);
        Runnable timeout=timeouts.remove(id);
        if(timeout!=null)handler.removeCallbacks(timeout);
    }
    void track(String id,String action){
        waiting.put(id,action);
        Runnable timeout=()->{
            clearRequest(id);
            toast("작업 상태를 확인하지 못했습니다. Termux 콘솔을 확인하세요.");
            render();refresh();
        };
        timeouts.put(id,timeout);
        handler.postDelayed(timeout,30000);
        fastUntil=SystemClock.elapsedRealtime()+12000;
        render();schedule(350);
    }
    void nextPoll(){
        boolean fast=!waiting.isEmpty()||SystemClock.elapsedRealtime()<fastUntil;
        schedule(fast?700:jobs.containsKey("@login")||jobs.containsValue("ts-serve")?3500:6000);
    }
    void send(boolean bg,String... params){
        boolean track=!params[0].equals("status")&&!params[0].equals("ac-token");
        if(track&&waiting.containsKey(params[1]))return;
        if(checkSelfPermission(PERM)!=0){setup();return;}
        try{
            ArrayList<String> args=new ArrayList<>(Arrays.asList("-c",asset("lite.sh",false),"risu-lite"));
            Collections.addAll(args,params);
            Intent reply=new Intent(this,LiteResult.class).setAction(params[0]).putExtra("id",params[1]);
            PendingIntent pending=PendingIntent.getBroadcast(this,UUID.randomUUID().hashCode(),reply,
                PendingIntent.FLAG_ONE_SHOT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0));
            Intent i=new Intent(CMD).setClassName("com.termux","com.termux.app.RunCommandService")
                .putExtra(CMD+"_PATH","/data/data/com.termux/files/usr/bin/bash")
                .putExtra(CMD+"_WORKDIR","/data/data/com.termux/files/home")
                .putExtra(CMD+"_ARGUMENTS",args.toArray(new String[0]))
                .putExtra(CMD+"_BACKGROUND",bg).putExtra(CMD+"_SESSION_ACTION","2")
                .putExtra(CMD+"_COMMAND_LABEL",params[1]+" · "+params[0]).putExtra(CMD+"_PENDING_INTENT",pending);
            ComponentName c=Build.VERSION.SDK_INT>=26?startForegroundService(i):startService(i);
            if(c==null)throw new IOException();
            if(track)track(params[1],params[0]);
        }catch(Exception e){ready=false;status="Termux 연결 설정을 확인하세요";render();}
    }
    private java.security.PrivateKey tokenKey;
    private int tokenRequest;
    private boolean foreground;

    @Override protected void onPause(){
        foreground=false;handler.removeCallbacks(poll);
        tokenKey=null;
        tokenRequest++;
        super.onPause();
    }

    void requestToken(){
        if(!ready){setup();return;}
        int request=++tokenRequest;
        new Thread(()->{
            try{
                java.security.KeyPair pair=TokenBridge.generate();
                runOnUiThread(()->{
                    if(!foreground||request!=tokenRequest)return;
                    tokenKey=pair.getPrivate();
                    send(true,"ac-token",AC,getApplicationInfo().sourceDir,
                        Base64.encodeToString(pair.getPublic().getEncoded(),Base64.NO_WRAP));
                    handler.postDelayed(()->{
                        if(request==tokenRequest&&tokenKey!=null){tokenKey=null;toast(ArchiveToken.ERROR);}
                    },15000);
                });
            }catch(Exception e){runOnUiThread(()->{if(request==tokenRequest)toast(ArchiveToken.ERROR);});}
        },"ArchiveToken").start();
    }

    void result(String action,String id,Bundle result){
        String out=result==null?"":result.getString("stdout","");
        if(action.equals("ac-token")){
            if(!foreground||tokenKey==null||!AC.equals(id))return;
            try{ArchiveToken.show(this,TokenBridge.decrypt(tokenKey,out.trim()));}
            catch(Exception e){toast(ArchiveToken.ERROR);}
            finally{tokenKey=null;}
            return;
        }
        if(action.equals("status")){
            ready=out.startsWith("OK\n")&&result.getInt("exitCode",-1)==0;
            status=ready?"Termux 연결됨":"Termux 연결 설정을 확인하세요";
            if(!ready)for(String key:new ArrayList<>(waiting.keySet()))clearRequest(key);
            if(ready&&out.equals(lastSnapshot)&&!versions.isEmpty()&&list.getChildCount()>1&&waiting.isEmpty()){nextPoll();return;}
            lastSnapshot=ready?out:"";
            jobs.clear();links.clear();online.clear();
            if(ready)for(String row:out.split("\n")){
                String[] v=row.split("\\|",-1);if(v.length!=5)continue;
                if(v[4].equals("online"))online.add(v[0]);
                if((v[0].equals("@login")||v[0].startsWith("@https-"))&&v[3].startsWith("https://"))links.put(v[0],v[3]);
                if(!v[2].equals("-"))jobs.put(v[0],v[2]);
                if(!v[1].equals(versions.put(v[0],v[1]))||forceCheck){
                    updates.remove(v[0]);check(v[0],v[1],v[3]);
                }
            }
            for(String key:new ArrayList<>(waiting.keySet())){
                String request=waiting.get(key);
                if("stop".equals(request)?!jobs.containsKey(key):request.equals(jobs.get(key)))clearRequest(key);
            }
            if(ready)nextPoll();
            forceCheck=false;render();return;
        }
        int code=result==null?-1:result.getInt("exitCode",-1);
        if(action.equals(waiting.get(id))&&(!action.equals("stop")||code!=0)){
            clearRequest(id);
            render();
        }
        if(action.equals("probe")){
            if(code==0&&out.startsWith("ts|"))probe(id,out);
            else toast("Termux 연결 상태를 확인하세요.");
            return;
        }
        if(action.equals("run")&&jobs.containsKey("@https-"+id))send(true,"stop","@https-"+id);
        if(code!=0&&code!=130){
            if(foreground&&action.startsWith("ts-"))message("Tailscale 작업 실패","Termux에서 해당 세션의 오류를 확인하세요.");
            else toast("작업 실패 · Termux 콘솔을 확인하세요.");
        }
        if(action.equals("backups")){if(code==0)backups(id,out);return;}
        refresh();
    }
    void check(String id,String version,String head){
        JSONObject p=profiles.get(id);
        if(p==null||Recipes.custom(id)||version.equals("-"))return;
        boolean special=id.equals(POST)||id.equals(AC);
        String[] fields=version.split(" ",2);
        String current=special?version.replace("-apk",""):fields.length==2?fields[1]:"";
        new Thread(()->{
            RisuUpdate u=RisuUpdate.remote(p.optString("repo"),p.optString("branch"),current,fields[0],
                "ref: refs/heads/"+head,special,id.equals(POST)&&!version.endsWith("-apk"));
            runOnUiThread(()->{if(!isDestroyed()&&version.equals(versions.get(id))){updates.put(id,u);render();}});
        }).start();
    }
    void execute(String action,String id,JSONObject p){
        if(!ready){setup();return;}
        if(action.equals("ts-install")&&Build.VERSION.SDK_INT<30){toast("Android 11 이상이 필요합니다.");return;}
        if(jobs.containsKey("@https-"+id)&&!action.equals("run")){toast("HTTPS를 먼저 중지하세요.");return;}
        if(id.equals(AC)&&jobs.containsKey(ArchiveControls.ID)){toast("아카센 종료 중입니다.");return;}
        if(jobs.containsKey(id)){toast("실행 중인 작업을 먼저 중지하세요.");return;}
        RisuUpdate update=updates.get(id);
        try{
            send(false,action,id,asset("manage.sh",true),asset("tailscale.sh",true),asset("bind.cjs",true),
                p.optString("repo","@recipe"),p.optString("port","6001"),getApplicationInfo().sourceDir,
                Build.SUPPORTED_ABIS[0],p.optString("branch"),action.equals("update")&&update!=null&&update.newer&&update.tag!=null?update.tag:"",
                p.optString(action),p.optString("stop"));
        }catch(IOException e){toast("실행 파일을 읽지 못했습니다.");}
    }
    void confirm(String text,Runnable yes){
        new AlertDialog.Builder(this).setMessage(text).setNegativeButton("취소",null).setPositiveButton("계속",(d,i)->yes.run()).show();
    }
    void task(String id,String action){
        JSONObject p=profiles.get(id);
        Runnable yes=()->execute(action,id,p);
        if(Recipes.custom(id))Recipes.confirm(this,p,action,yes);
        else if(action.equals("run"))yes.run();
        else confirm(p.optString("repo")+"\n"+(action.equals("install")?"설치":"업데이트")+"를 진행할까요? Termux 패키지도 변경될 수 있습니다.",yes);
    }
    void backups(String id,String out){
        List<String> names=new ArrayList<>();names.add("＋ 새 백업 만들기");
        for(String s:out.split("\n"))if(s.endsWith(".tar"))names.add(s);
        new AlertDialog.Builder(this).setTitle("백업 관리").setItems(names.toArray(new String[0]),(d,i)->{
            JSONObject p=profiles.get(id);
            if(i==0){execute("backup",id,p);return;}
            String name=names.get(i);
            new AlertDialog.Builder(this).setTitle(name).setItems(new String[]{"복원","삭제"},(dd,j)->
                confirm(j==0?"현재 데이터를 백업으로 교체할까요?":"이 백업을 영구 삭제할까요?",
                    ()->execute((j==0?"restore:":"delete:")+name,id,p))).show();
        }).show();
    }

    void save(){
        lastSnapshot="";
        getPreferences(0).edit().putString("profiles",new JSONObject(profiles).toString()).apply();
        render();refresh();
    }
    boolean used(String id,int port){
        for(String k:profiles.keySet())if(!k.equals(id)&&profiles.get(k).optInt("port")==port)return true;
        return false;
    }
    int next(){int n=6003;while(used("",n))n++;return n;}
    void recipe(String id){
        Recipes.edit(this,profiles.getOrDefault(id,new JSONObject()),next(),new Recipes.Owner(){
            public boolean taken(int port){return used(id,port);}
            public void save(JSONObject value){profiles.put(id,value);LiteActivity.this.save();}
            public void remove(){favorites.remove(id);profiles.remove(id);LiteActivity.this.save();}
        });
    }
    void configure(String id){
        boolean fresh=id.isEmpty();
        JSONObject p=profiles.getOrDefault(id,new JSONObject());
        LinearLayout box=new LinearLayout(this);box.setOrientation(1);
        EditText repo=new EditText(this),branch=new EditText(this),port=new EditText(this);
        for(EditText v:new EditText[]{repo,branch,port}){v.setSingleLine();box.addView(v);}
        repo.setHint("제작자/저장소");branch.setHint("브랜치 · 비우면 기본");
        repo.setText(p.optString("repo"));branch.setText(p.optString("branch"));
        port.setText(""+p.optInt("port",next()));port.setInputType(2);
        repo.setEnabled(fresh);branch.setEnabled(fresh);

        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(fresh?"PocketRisu 포크 추가":"프로필 · 포트 설정")
            .setView(box).setPositiveButton("저장",null).setNegativeButton("취소",null);
        if(!fresh&&!versions.getOrDefault(id,"-").equals("-"))b.setNegativeButton("폴더 초기화",(d,i)->confirm("~/"+id+" 안의 모든 파일과 데이터를 영구 삭제할까요? 실행 중인 서버를 중지하고 외부에 먼저 백업하세요.",()->execute("reset",id,p)));
        if(p.optBoolean("added"))b.setNeutralButton("목록에서 제거",(d,i)->confirm("설치 파일은 남기고 목록에서 제거할까요?",()->{favorites.remove(id);profiles.remove(id);save();}));
        AlertDialog dialog=b.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String r=repo.getText().toString().trim().replaceFirst("^https://github.com/","").replaceFirst("\\.git$","");
            String br=branch.getText().toString().trim();
            int n;
            try{n=Integer.parseInt(port.getText().toString());}catch(Exception e){n=0;}
            if(n<1024||n>65535||used(id,n)){port.setError("다른 포트를 선택하세요.");return;}
            if(!ManagerUpgrade.validRepo(r)){repo.setError("제작자/저장소 형식으로 입력하세요.");return;}
            if(!br.isEmpty()&&(!br.matches("[A-Za-z0-9_][A-Za-z0-9_./-]{0,150}")||br.contains(".."))){branch.setError("브랜치를 확인하세요.");return;}
            String key=fresh?r.split("/")[1]:id;
            if(fresh){
                String base=key;
                int index=2;
                while(profiles.containsKey(key)||Recipes.custom(key)||key.equals("storage")||key.equals("bin"))
                    key=base+"-"+index++;
            }
            try{
                if(fresh)p.put("repo",r).put("name",key).put("branch",br).put("added",true);
                profiles.put(key,p.put("port",n));save();dialog.dismiss();
            }catch(JSONException e){toast("입력을 확인하세요.");}
        });
    }
    void chip(LinearLayout header,String label,boolean accent,Runnable click){
        TextView v=new TextView(this);
        v.setText(label);v.setTextSize(13);v.setGravity(Gravity.CENTER);
        v.setTextColor(accent?0xff102624:0xffe7f3f7);v.setPadding(dp(9),dp(8),dp(9),dp(8));
        v.setMinHeight(dp(39));
        GradientDrawable fill=new GradientDrawable();fill.setCornerRadius(dp(10));fill.setColor(accent?0xff80e6cb:0xff2a4046);
        v.setBackground(fill);v.setOnClickListener(x->click.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.setMargins(dp(4),0,dp(6),0);
        header.addView(v,lp);
    }
    void spinner(LinearLayout parent){
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);
        bar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xff80e6cb));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(18),dp(18));
        lp.rightMargin=dp(5);
        parent.addView(bar,lp);
    }
    String progress(String id){
        String action=waiting.getOrDefault(id,jobs.get(id));
        if(action==null)return null;
        switch(action){
            case "stop":return id.startsWith("@https-")?"HTTPS 중지 중":"중지 중";
            case "run":return online.contains(id)?null:"시작 중";
            case "ts-run":
                String state=versions.getOrDefault(TS,"");
                return waiting.containsKey(TS)||"installed".equals(state)||"Starting".equals(state)?"시작 중":null;
            case "ts-login":return "로그인 중";
            case "probe":return "HTTPS 확인 중";
            case "ts-serve":return links.containsKey(id)?null:"HTTPS 준비 중";
            case "ts-install":case "install":return "설치 중";
            case "update":return "업데이트 중";
            case "ac-stop":return "강제 중지 중";
            case "backups":return "목록 확인 중";
            case "backup":return "백업 중";
            case "reset":return "초기화 중";
            default:return action.startsWith("restore:")?"복원 중":action.startsWith("delete:")?"삭제 중":"작업 중";
        }
    }
    boolean locked(String id){
        return waiting.containsKey(id)||waiting.containsKey("@https-"+id)||
            (AC.equals(id)&&(waiting.containsKey(ArchiveControls.ID)||jobs.containsKey(ArchiveControls.ID)));
    }
    void checkVersions(){
        lastSnapshot="";
        updates.clear();
        forceCheck=true;
        upgrade.checked=0;
        upgrade.check(false);
        refresh();render();
    }
    LinearLayout card(String name,String info){return card(name,info,null);}
    LinearLayout card(String name,String info,String id){
        LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(dp(12),dp(12),dp(12),dp(10));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff19282b);bg.setCornerRadius(dp(17));box.setBackground(bg);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);list.addView(box,lp);
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);box.addView(header);
        TextView title=new TextView(this);title.setText(name);title.setTextSize(20);title.setTextColor(0xff92f4da);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(id==null&&name.equals("Risu Manager Lite")){
            chip(header,"앱 업데이트",upgrade.available(),upgrade::dialog);
            chip(header,"버전 확인",false,this::checkVersions);
            if(upgrade.working){
                for(int i=1;i<header.getChildCount();i++)header.getChildAt(i).setEnabled(false);
            }
        }
        if(id!=null){
            RisuUpdate update=updates.get(id);
            String phase=progress(id);
            if(phase==null)phase=progress("@https-"+id);
            if(AC.equals(id)&&progress(ArchiveControls.ID)!=null)phase=progress(ArchiveControls.ID);
            if(phase==null&&update!=null&&update.newer)chip(header,"업데이트",true,()->{
                if(online.contains(id)||jobs.containsKey(id)||jobs.containsKey("@https-"+id)){
                    toast("서버와 HTTPS를 먼저 중지하세요.");return;
                }
                task(id,"update");
            });
            boolean up=online.contains(id),active=jobs.containsKey(id);
            TextView badge=new TextView(this);
            badge.setTextSize(12);
            String state=up?(active?"실행 중":"외부 실행"):
                !Recipes.custom(id)&&"-".equals(versions.get(id))?"미설치":"중지됨";
            if(phase!=null)spinner(header);
            badge.setText(phase!=null?phase:"●  "+state);
            badge.setTextColor(phase!=null?0xffffcf82:up?0xff80e6cb:0xffadc1c9);
            header.addView(badge);
        }
        if(id!=null)favorites.button(header,id,name,this::render);
        TextView sub=new TextView(this);sub.setText(info);sub.setTextColor(0xffc1d1d3);sub.setPadding(0,dp(4),0,dp(6));
        if(AC.equals(id)&&(!"-".equals(versions.get(id))||online.contains(id)||jobs.containsKey(id))){
            LinearLayout infoRow=new LinearLayout(this);infoRow.setGravity(Gravity.CENTER_VERTICAL);box.addView(infoRow);
            infoRow.addView(sub,new LinearLayout.LayoutParams(0,-2,3));
            boolean stopping=jobs.containsKey(ArchiveControls.ID);
            Button stop=new Button(this);stop.setText(stopping?"종료 중…":"강제 중지");stop.setTextSize(13);stop.setPadding(0,0,0,0);
            GradientDrawable fill=new GradientDrawable();fill.setColor(0xff683539);fill.setCornerRadius(dp(10));stop.setBackground(fill);
            stop.setTextColor(0xffffecec);
            LinearLayout.LayoutParams lpStop=new LinearLayout.LayoutParams(0,dp(46),1);
            lpStop.setMargins(dp(2),0,dp(2),dp(3));infoRow.addView(stop,lpStop);
            stop.setEnabled(!locked(id));
            stop.setOnClickListener(v->{
                if(stopping || (jobs.containsKey(AC) && !"run".equals(jobs.get(AC)))){toast("진행 중인 작업을 기다려 주세요.");return;}
                ArchiveControls.confirm(this,()->execute(ArchiveControls.ACTION,ArchiveControls.ID,profiles.get(AC)));
            });
        }else if(id==null&&name.equals("Risu Manager Lite")&&upgrade.working){
            LinearLayout line=new LinearLayout(this);line.setGravity(Gravity.CENTER_VERTICAL);
            spinner(line);sub.setText("v"+upgrade.installed.versionName+"  /  "+upgrade.state);
            line.addView(sub);box.addView(line);
        }else box.addView(sub);
        return box;
    }
    void lockRow(LinearLayout box){
        LinearLayout line=(LinearLayout)box.getChildAt(box.getChildCount()-1);
        for(int i=0;i<line.getChildCount();i++)line.getChildAt(i).setEnabled(false);
        line.setAlpha(0.55f);
    }
    void row(LinearLayout box,Object... items){
        LinearLayout line=new LinearLayout(this);box.addView(line);
        for(int i=0;i<items.length;i+=2){
            Runnable task=(Runnable)items[i+1];
            Button b=new Button(this);b.setText((String)items[i]);b.setAllCaps(false);b.setTextSize(13);b.setPadding(0,0,0,0);
            boolean accent=items[i].equals("실행")||items[i].equals("＋ 고급")||items[i].equals("설치")||items[i].toString().startsWith("앱 업데이트 ·");
            GradientDrawable fill=new GradientDrawable();fill.setCornerRadius(dp(10));fill.setColor(accent?0xff80e6cb:0xff2a4046);
            b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x3380e6cb),fill,null));
            b.setTextColor(accent?0xff102623:0xffecfffa);b.setOnClickListener(v->task.run());
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(46),1);lp.setMargins(dp(2),dp(3),dp(2),dp(3));
            line.addView(b,lp);
        }
    }
    void menu(String title,LinkedHashMap<String,Runnable> options){
        String[] labels=options.keySet().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle(title).setItems(labels,(d,i)->options.get(labels[i]).run())
            .setNegativeButton("닫기",null).show();
    }
    void tools(){
        LinkedHashMap<String,Runnable> m=new LinkedHashMap<>();
        m.put(upgrade.title(),upgrade::dialog);
        m.put("Termux 연결 설정",this::setup);
        menu("Lite 설정",m);
    }
    void addProfile(){
        LinkedHashMap<String,Runnable> m=new LinkedHashMap<>();
        m.put("PocketRisu 포크",()->configure(""));
        m.put("고급 · 명령 / JSON",()->recipe(Recipes.folder()));
        menu("프로필 추가",m);
    }
    void settings(String id){
        JSONObject p=profiles.get(id);
        boolean custom=Recipes.custom(id);
        boolean active=jobs.containsKey(id)||online.contains(id)||jobs.containsKey("@https-"+id);
        String version=versions.getOrDefault(id,"-");
        LinkedHashMap<String,Runnable> m=new LinkedHashMap<>();
        if(AC.equals(id))m.put("JS 연결 안내 · 토큰 확인",()->ArchiveControls.connection(this,version,
            "http://127.0.0.1:"+p.optInt("port"),this::open,this::requestToken));
        if(!active){
            m.put(custom?"명령 및 프로필 편집":"프로필 · 포트 설정",()->{if(custom)recipe(id);else configure(id);});
            if(custom&&!p.optString("install").isEmpty())m.put("설치",()->task(id,"install"));
            if(custom?!p.optString("update").isEmpty():!version.equals("-"))m.put("업데이트",()->task(id,"update"));
            if(!custom&&!version.equals("-"))m.put("백업 관리",()->send(true,"backups",id));
        }
        RisuUpdate u=updates.get(id);
        if(u!=null)m.put("변경 내역",()->new AlertDialog.Builder(this).setTitle(u.status).setMessage(u.notes)
            .setPositiveButton("GitHub",(d,i)->open(u.link)).setNegativeButton("닫기",null).show());
        m.put("Termux 콘솔",this::terminal);
        menu(p.optString("name")+(active?" · 중지 후 편집 가능":""),m);
    }
    void message(String title,String text){
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("확인",null)
            .setNeutralButton("Termux 열기",(d,i)->terminal()).show();
    }
    void share(String id){
        JSONObject p=profiles.get(id);
        String host="127.0.0.1:"+p.optInt("port");
        confirm("Tailscale 기기에 "+p.optString("name")+" ("+host+")을 공유할까요?\n\n"+
            (!"run".equals(jobs.get(id))?"Lite 밖에서 시작한 서버입니다. 해당 포트가 맞는지 확인하세요.\n\n":"")+
            "먼저 서버 비밀번호나 토큰을 설정하세요.",()->send(true,"probe",id,p.optString("port")));
    }
    void probe(String id,String out){
        JSONObject p=profiles.get(id);
        if(p==null)return;
        String[] ts=out.split("\n")[0].split("\\|",-1);
        if(ts.length!=3||!ts[2].equals(p.optString("port"))){toast("포트를 다시 확인하세요.");return;}
        if(!out.contains("\nonline\n")){message("로컬 서버 응답 없음","127.0.0.1:"+p.optInt("port")+" 포트를 확인하세요. 서버가 시작된 뒤 다시 시도하세요.");return;}
        if(out.contains("\npassword\n")){message("비밀번호 필요","먼저 열기를 눌러 RisuPost 비밀번호를 설정하세요.");return;}
        if(!ts[1].equals("Running")){message("Tailscale 연결 필요",tsLabel(ts[1])+"\n상단의 Tailscale 카드에서 연결을 확인하세요.");refresh();return;}
        execute("ts-serve","@https-"+id,p);
    }
    String tsLabel(String state){
        switch(state){
            case "Running":return "연결됨";
            case "NeedsLogin":case "Stopped":return "로그인 또는 연결 필요";
            case "NeedsMachineAuth":return "기기 승인 필요";
            case "Starting":return "연결 중";
            case "installed":return "설치됨 · 실행 필요";
            case "incomplete":return "Termux의 tailscale과 tailscaled-start를 확인하세요.";
            case "-":return "미설치";
            default:return "상태 확인 중";
        }
    }
    void link(LinearLayout box,String id){
        String url=links.get(id);
        if(url==null)return;
        android.net.Uri uri=Uri.parse(url);
        String host=uri.getHost();
        if(!"https".equals(uri.getScheme())||host==null||uri.getUserInfo()!=null)return;
        boolean auth=host.equals("login.tailscale.com")||host.equals("controlplane.tailscale.com");
        if(!auth&&!host.endsWith(".ts.net"))return;
        TextView text=new TextView(this);text.setTextColor(0xff92f4da);text.setTextSize(14);
        text.setPadding(dp(4),dp(12),dp(4),dp(10));
        text.setText(auth?"Tailscale 로그인 · 승인 링크 열기 ↗":url+"\n탭하여 주소 복사");
        text.setOnClickListener(v->{
            if(auth)open(url);
            else{
                ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("HTTPS",url));
                toast("HTTPS 주소를 복사했습니다.");
            }
        });
        box.addView(text);
    }
    void network(){
        String state=versions.getOrDefault(TS,""),job=jobs.get(TS);
        boolean login=jobs.containsKey("@login"),running="Running".equals(state);
        String phase=progress("@login");
        if(phase==null)phase=progress(TS);
        LinearLayout ts=card("Tailscale",phase!=null?phase:running?"●  실행 중 · 연결됨":tsLabel(state));
        if(phase!=null)spinner((LinearLayout)ts.getChildAt(0));
        JSONObject empty=new JSONObject();
        if(login)link(ts,"@login");
        if("ts-install".equals(job)||"incomplete".equals(state))return;
        if("-".equals(state)&&job==null){
            row(ts,"설치",(Runnable)()->confirm("Termux에 Tailscale을 설치할까요?",()->execute("ts-install",TS,empty)));
        }else if("installed".equals(state)&&job==null){
            row(ts,"실행",(Runnable)()->execute("ts-run",TS,empty));
        }else{
            List<Object> buttons=new ArrayList<>();
            if(!running&&!state.isEmpty()&&!state.equals("installed"))Collections.addAll(buttons,login?"로그인 취소":"로그인",(Runnable)()->{
                if(login)send(true,"stop","@login");else execute("ts-login","@login",empty);
            });
            if("ts-run".equals(job))Collections.addAll(buttons,"중지",(Runnable)()->send(true,"stop",TS));
            if(buttons.isEmpty())return;
            row(ts,buttons.toArray());
        }
        if(waiting.containsKey(TS)||waiting.containsKey("@login"))lockRow(ts);
    }
    void render(){
        if(isDestroyed())return;
        list.removeAllViews();
        LinearLayout top=card("Risu Manager Lite","v"+upgrade.installed.versionName+"  /  "+status);
        row(top,"Termux",(Runnable)this::terminal,ready?"＋ 프로필":"연결 설정",(Runnable)()->{if(ready)addProfile();else setup();},
            "앱 설정",(Runnable)this::tools);
        TextView hint=new TextView(this);
        hint.setText("처음 한 번은 Termux를 직접 실행해 주세요.");
        hint.setTextSize(13);hint.setTextColor(0xffc1d1d3);hint.setPadding(dp(4),dp(5),0,dp(2));
        top.addView(hint);
        if(!ready)return;
        network();
        List<String> cards=new ArrayList<>(profiles.keySet());
        cards.sort(Comparator.comparing(id->!favorites.has(id)));
        for(String id:cards){
            JSONObject p=profiles.get(id);
            boolean custom=Recipes.custom(id),busy=jobs.containsKey(id),up=online.contains(id);
            String version=versions.getOrDefault(id,"-"),https="@https-"+id;
            RisuUpdate u=updates.get(id);
            boolean sharing=jobs.containsKey(https),running="run".equals(jobs.get(id));
            String info=up&&!running?"  /  포트 사용 중":custom?"  /  명령 프로필":u!=null?"  /  "+u.status:
                version.equals("-")?"":"  /  "+version;
            if(sharing&&links.containsKey(https))info+=" · HTTPS";
            LinearLayout box=card(p.optString("name"),"로컬  ·  "+p.optInt("port")+info,id);
            boolean missing=!custom&&version.equals("-");
            List<Object> actions=new ArrayList<>();
            if(busy)Collections.addAll(actions,"중지",(Runnable)()->send(true,"stop",id));
            else if(!up&&!sharing)Collections.addAll(actions,missing?"설치":"실행",(Runnable)()->task(id,missing?"install":"run"));
            if(up)Collections.addAll(actions,"열기",(Runnable)()->open("http://127.0.0.1:"+p.optInt("port")));
            if(sharing)Collections.addAll(actions,"HTTPS 중지",(Runnable)()->send(true,"stop",https));
            else if(up||running)Collections.addAll(actions,"HTTPS",(Runnable)()->share(id));
            Collections.addAll(actions,"설정",(Runnable)()->settings(id));
            row(box,actions.toArray());
            if(locked(id))lockRow(box);
            if(sharing)link(box,https);
        }
    }
}
