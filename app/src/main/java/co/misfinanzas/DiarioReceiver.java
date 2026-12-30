package co.misfinanzas;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Una vez al dia (y al prender el telefono): revisa suscripciones y programa el dia siguiente. */
public class DiarioReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        final Context app = c.getApplicationContext();
        final PendingResult fin = goAsync();
        new Thread(() -> {
            try { Avisos.programar(app); Sms.sincronizar(app); Avisos.suscripciones(app); }
            catch (Exception e) { Log.e("MisFinanzas", "diario", e); }
            finally { fin.finish(); }
        }).start();
    }
}
