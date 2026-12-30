package co.misfinanzas;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Al llegar un SMS espera a que quede guardado en la bandeja y sincroniza. */
public class SmsReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        final Context app = c.getApplicationContext();
        final PendingResult fin = goAsync();
        new Thread(() -> {
            try { Thread.sleep(3000); Sms.sincronizar(app); }
            catch (Exception e) { Log.e("MisFinanzas", "sms", e); }
            finally { fin.finish(); }
        }).start();
    }
}
