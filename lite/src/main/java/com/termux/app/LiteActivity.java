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
    boolean ready;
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
        render();upgrade.check(false);
    }
    @Override protected void onResume(){super.onResume();foreground=true;refresh();}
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
                ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Termux",SETUP));terminal();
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
        for(String id:profiles.keySet()){ids.add(id);ids.add("@https-"+id);}
        send(true,ids.toArray(new String[0]));
    }
    void send(boolean bg,String... params){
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
                .putExtra(CMD+"_BACKGROUND",bg).putExtra(CMD+"_SESSION_ACTION","0")
                .putExtra(CMD+"_COMMAND_LABEL",params[1]+" · "+params[0]).putExtra(CMD+"_PENDING_INTENT",pending);
            ComponentName c=Build.VERSION.SDK_INT>=26?startForegroundService(i):startService(i);
            if(c==null)throw new IOException();
            if(!bg||params[0].equals("stop"))handler.postDelayed(()->{if(hasWindowFocus())refresh();},1200);
        }catch(Exception e){ready=false;status="Termux 연결 설정을 확인하세요";render();}
    }
    private java.security.PrivateKey tokenKey;
    private int tokenRequest;
    private boolean foreground;

    @Override protected void onPause(){
        foreground=false;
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
            jobs.clear();
            if(ready)for(String row:out.split("\n")){
                String[] v=row.split("\\|",-1);if(v.length!=4)continue;
                if(!v[2].equals("-"))jobs.put(v[0],v[2]);
                if(!v[1].equals(versions.put(v[0],v[1]))){
                    updates.remove(v[0]);check(v[0],v[1],v[3]);
                }
            }
            render();return;
        }
        int code=result==null?-1:result.getInt("exitCode",-1);
        if(code!=0&&code!=130)toast("작업 실패 · Termux 콘솔을 확인하세요.");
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
        if(action.equals("ts-serve")&&(!"run".equals(jobs.get(id.substring(7)))||!"ts-run".equals(jobs.get(TS)))){toast("서버와 Tailscale을 먼저 실행하세요.");return;}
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
        if(id.equals(AC))ArchiveControls.addGuide(this,box,versions.getOrDefault(id,"-"),"http://127.0.0.1:"+p.optInt("port"),this::open,this::requestToken);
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
    LinearLayout card(String name,String info){return card(name,info,null);}
    LinearLayout card(String name,String info,String id){
        LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(dp(12),dp(12),dp(12),dp(10));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff19282b);bg.setCornerRadius(dp(17));box.setBackground(bg);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);list.addView(box,lp);
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);box.addView(header);
        TextView title=new TextView(this);title.setText(name);title.setTextSize(20);title.setTextColor(0xff92f4da);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(id!=null)favorites.button(header,id,name,this::render);
        TextView sub=new TextView(this);sub.setText(info);sub.setTextColor(0xffc1d1d3);sub.setPadding(0,dp(4),0,dp(6));
        if(AC.equals(id)){
            LinearLayout infoRow=new LinearLayout(this);infoRow.setGravity(Gravity.CENTER_VERTICAL);box.addView(infoRow);
            infoRow.addView(sub,new LinearLayout.LayoutParams(0,-2,3));
            boolean stopping=jobs.containsKey(ArchiveControls.ID);
            Button stop=new Button(this);stop.setText(stopping?"종료 중…":"강제 중지");stop.setTextSize(13);stop.setPadding(0,0,0,0);
            GradientDrawable fill=new GradientDrawable();fill.setColor(0xff683539);fill.setCornerRadius(dp(10));stop.setBackground(fill);
            stop.setTextColor(0xffffecec);
            LinearLayout.LayoutParams lpStop=new LinearLayout.LayoutParams(0,dp(46),1);
            lpStop.setMargins(dp(2),0,dp(2),dp(3));infoRow.addView(stop,lpStop);
            stop.setOnClickListener(v->{
                if(stopping || (jobs.containsKey(AC) && !"run".equals(jobs.get(AC)))){toast("진행 중인 작업을 기다려 주세요.");return;}
                ArchiveControls.confirm(this,()->execute(ArchiveControls.ACTION,ArchiveControls.ID,profiles.get(AC)));
            });
        }else box.addView(sub);
        return box;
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
    void render(){
        if(isDestroyed())return;
        list.removeAllViews();
        LinearLayout top=card("Risu Manager   /   Lite",status);
        row(top,"Termux",(Runnable)this::terminal,"연결 설정",(Runnable)this::setup,"버전 확인",(Runnable)()->{versions.clear();refresh();});
        row(top,upgrade.title(),(Runnable)upgrade::dialog,"＋ 포크",(Runnable)()->configure(""),"＋ 고급",(Runnable)()->recipe(Recipes.folder()));
        LinearLayout ts=card("Tailscale",jobs.containsKey(TS)?"진행 중 · "+jobs.get(TS):"로그인 후 서버의 HTTPS 버튼을 누르세요.");
        JSONObject empty=new JSONObject();
        row(ts,"설치",(Runnable)()->confirm("Termux에 Tailscale을 설치할까요?",()->execute("ts-install",TS,empty)),
            jobs.containsKey(TS)?"중지":"실행",(Runnable)()->{if(jobs.containsKey(TS))send(true,"stop",TS);else execute("ts-run",TS,empty);},
            "로그인",(Runnable)()->execute("ts-login","@login",empty));
        List<String> cards=new ArrayList<>(profiles.keySet());
        cards.sort(Comparator.comparing(id->!favorites.has(id)));
        for(String id:cards){
            JSONObject p=profiles.get(id);
            boolean custom=Recipes.custom(id),busy=jobs.containsKey(id);
            String version=versions.getOrDefault(id,"-"),https="@https-"+id;
            RisuUpdate u=updates.get(id);
            String info=busy?"진행 중 · "+jobs.get(id):custom?"명령 프로필":u!=null?u.status:!ready?"연결 대기":version.equals("-")?"미설치":version;
            LinearLayout box=card(p.optString("name")+"   ·   "+p.optInt("port"),info,id);
            boolean missing=!custom&&version.equals("-");
            row(box,busy?"중지":missing?"설치":"실행",(Runnable)()->{if(busy)send(true,"stop",id);else task(id,missing?"install":"run");},
                "열기",(Runnable)()->open("http://127.0.0.1:"+p.optInt("port")),
                jobs.containsKey(https)?"HTTPS 중지":"HTTPS",(Runnable)()->{if(jobs.containsKey(https))send(true,"stop",https);else confirm("서버 비밀번호나 토큰을 먼저 설정하세요. Tailscale에서 접근 가능한 기기에 이 서버를 공유할까요?",()->execute("ts-serve",https,p));},
                "설정",(Runnable)()->{if(id.equals(AC)&&(busy||jobs.containsKey(https)))ArchiveControls.connection(this,version,"http://127.0.0.1:"+p.optInt("port"),this::open,this::requestToken);
                    else if(busy||jobs.containsKey(https))toast("먼저 중지하세요.");else if(custom)recipe(id);else configure(id);});
            if(!busy){
                List<Object> actions=new ArrayList<>();
                if(custom&&!p.optString("install").isEmpty())Collections.addAll(actions,"설치",(Runnable)()->task(id,"install"));
                if(custom?!p.optString("update").isEmpty():!version.equals("-"))Collections.addAll(actions,"업데이트",(Runnable)()->task(id,"update"));
                if(u!=null)Collections.addAll(actions,"변경 내역",(Runnable)()->new AlertDialog.Builder(this).setTitle(u.status).setMessage(u.notes)
                    .setPositiveButton("GitHub",(d,i)->open(u.link)).setNegativeButton("닫기",null).show());
                if(!custom&&!version.equals("-"))Collections.addAll(actions,"백업 관리",(Runnable)()->send(true,"backups",id));
                if(!actions.isEmpty())row(box,actions.toArray());
            }
        }

    }
}
