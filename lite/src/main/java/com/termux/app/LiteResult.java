package com.termux.app;

import android.content.*;
import java.lang.ref.WeakReference;

public class LiteResult extends BroadcastReceiver {
    static WeakReference<LiteActivity> current=new WeakReference<>(null);
    @Override public void onReceive(Context context,Intent intent){
        LiteActivity a=current.get();
        if(a!=null&&!a.isDestroyed())a.result(intent.getAction(),intent.getStringExtra("id"),intent.getBundleExtra("result"));
    }
}
