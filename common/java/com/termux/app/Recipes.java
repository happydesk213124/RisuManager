package com.termux.app;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.text.InputType;
import android.widget.*;
import org.json.*;
import java.util.*;

final class Recipes {
    static final String[] keys={"name","port","install","run","update","stop"};
    static final String[] labels={"이름","포트","설치","실행","업데이트","중지 후 정리"};
    interface Owner {
        boolean taken(int port);
        void save(JSONObject value);
        void remove();
    }
    static String folder(){return "Custom-"+UUID.randomUUID().toString().replace("-","");}
    static boolean custom(String id){return id.matches("Custom-[a-f0-9]{32}");}
    static void edit(Activity a,JSONObject original,int next,Owner owner){
        ScrollView scroll=new ScrollView(a);
        LinearLayout list=new LinearLayout(a);list.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(18*a.getResources().getDisplayMetrics().density);list.setPadding(pad,0,pad,pad);
        scroll.addView(list);
        TextView tip=new TextView(a);
        tip.setText("한 줄에 한 명령씩 위에서 아래로 실행합니다. 오류가 나면 중단합니다.\n$APP_DIR = 전용 폴더 · $PORT = 포트\n실행 명령은 서버를 앞에서 계속 실행하도록 작성하세요. 중지는 Ctrl+C 후 정리 명령을 실행합니다.\n\n명령은 Termux 전체에 접근합니다. 출처를 모르는 JSON은 사용하지 마세요.");
        list.addView(tip);
        Button sample=new Button(a);sample.setText("예제 채우기 · Python 로컬 서버");list.addView(sample);
        Button json=new Button(a);json.setText("JSON 붙여넣기 / 복사");list.addView(json);
        EditText[] fields=new EditText[keys.length];
        for(int i=0;i<keys.length;i++){
            TextView label=new TextView(a);label.setText(labels[i]+(i==2||i>3?" · 선택":""));list.addView(label);
            EditText f=fields[i]=new EditText(a);list.addView(f);
            f.setText(original.optString(keys[i],i==1?""+next:""));
            if(i<2)f.setSingleLine();
            if(i==1)f.setInputType(InputType.TYPE_CLASS_NUMBER);
            if(i>=2){f.setTypeface(Typeface.MONOSPACE);f.setTextSize(14);f.setMinLines(2);
                f.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);}
        }
        sample.setOnClickListener(v->{
            fields[0].setText("로컬 웹 서버");
            fields[2].setText("pkg install -y python\nmkdir -p data\necho 'Risu Manager' > data/index.html");
            fields[3].setText("python -m http.server \"$PORT\" --bind 127.0.0.1 --directory data");
            fields[4].setText("pkg install -y python");fields[5].setText("");
        });
        json.setOnClickListener(v->{
            EditText box=new EditText(a);box.setTextSize(14);box.setMinLines(5);box.setMaxLines(12);
            try{box.setText(values(fields).toString(2));}catch(Exception ignored){}
            new AlertDialog.Builder(a).setTitle("명령 프로필 JSON").setView(box)
                .setMessage("키나 비밀번호는 공유하지 마세요. 불러온 뒤 각 명령을 검토하고 저장하세요.")
                .setNeutralButton("복사",(d,i)->((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("프로필",box.getText().toString())))
                .setNegativeButton("취소",null).setPositiveButton("불러오기",(d,i)->{
                    try{
                        JSONObject j=new JSONObject(box.getText().toString());
                        String[] texts=new String[keys.length];
                        for(int k=0;k<keys.length;k++){
                            Object value=j.opt(keys[k]);
                            if(value instanceof JSONArray){
                                JSONArray array=(JSONArray)value;StringBuilder lines=new StringBuilder();
                                for(int l=0;l<array.length();l++)lines.append(array.getString(l)).append('\n');
                                texts[k]=lines.toString().trim();
                            }else texts[k]=j.optString(keys[k],"");
                        }
                        if(texts[0].isEmpty()||texts[3].isEmpty())throw new JSONException("missing");
                        for(int k=0;k<keys.length;k++)fields[k].setText(texts[k]);
                    }catch(Exception e){Toast.makeText(a,"JSON 형식과 name, port, run을 확인하세요.",1).show();}
                }).show();
        });
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle("고급 프로필").setView(scroll)
            .setPositiveButton("저장",null).setNegativeButton("취소",null);
        if(original.has("name"))builder.setNeutralButton("목록에서 제거",(d,i)->
            new AlertDialog.Builder(a).setMessage("명령 프로필을 제거할까요? 설치 폴더와 데이터는 남습니다.")
                .setNegativeButton("취소",null).setPositiveButton("제거",(dd,ii)->owner.remove()).show());
        AlertDialog dialog=builder.show();
        dialog.getButton(-1).setOnClickListener(v->{
            try{
                JSONObject j=values(fields);int port=j.optInt("port",0);
                if(j.getString("name").isEmpty()){fields[0].setError("이름을 입력하세요.");return;}
                if(port<1024||port>65535||owner.taken(port)){fields[1].setError("사용 가능한 포트를 입력하세요.");return;}
                if(j.getString("run").isEmpty()){fields[3].setError("실행 명령을 입력하세요.");return;}
                if(j.toString().getBytes("UTF-8").length>24000)throw new JSONException("size");
                j.put("port",port);owner.save(j);dialog.dismiss();
            }catch(Exception e){Toast.makeText(a,"입력값과 명령 길이(24KB 이하)를 확인하세요.",1).show();}
        });
    }
    static JSONObject values(EditText[] fields)throws JSONException{
        JSONObject j=new JSONObject();
        for(int i=0;i<keys.length;i++)j.put(keys[i],fields[i].getText().toString().replace("\r","").trim());
        return j;
    }
    static void confirm(Activity a,JSONObject j,String action,Runnable yes){
        String text=j.optString(action);
        if(action.equals("run")&&!j.optString("stop").isEmpty())text+="\n\n중지 후\n"+j.optString("stop");
        new AlertDialog.Builder(a).setTitle(j.optString("name")+" · 명령 확인")
            .setMessage("Termux에서 다음 명령을 실행합니다.\n\n"+text)
            .setNegativeButton("취소",null).setPositiveButton("실행",(d,i)->yes.run()).show();
    }
}
