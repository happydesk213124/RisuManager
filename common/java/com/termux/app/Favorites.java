package com.termux.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Favorites {
    private final SharedPreferences prefs;

    Favorites(Context context) {
        prefs=context.getSharedPreferences("profileFavorites",Context.MODE_PRIVATE);
    }

    boolean has(String id){return prefs.getBoolean(id,false);}
    void remove(String id){prefs.edit().remove(id).apply();}

    void button(LinearLayout header,String id,String name,Runnable refresh){
        boolean pinned=has(id);
        TextView star=new TextView(header.getContext());
        star.setText(pinned?"★":"☆");
        star.setContentDescription(name+(pinned?" 즐겨찾기 해제":" 즐겨찾기 추가"));
        star.setTextColor(pinned?0xff80e6cb:0xffa2b5c3);
        star.setGravity(Gravity.CENTER);
        star.setTextSize(25);
        int size=Math.round(48*star.getResources().getDisplayMetrics().density);
        header.addView(star,size,size);
        star.setOnClickListener(v->{
            if(pinned)remove(id);
            else prefs.edit().putBoolean(id,true).apply();
            refresh.run();
        });
    }
}
