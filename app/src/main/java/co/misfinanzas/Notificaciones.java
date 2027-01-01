package co.misfinanzas;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

/** Android entrega todas las notificaciones; aqui solo se leen las de las apps de los bancos y el resto se descarta. */
public class Notificaciones extends NotificationListenerService {
    static boolean permiso(Context c) {
        return c.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(c, Notificaciones.class));
    }

    private static String banco(String app) {
        switch (app) {
            case "com.nequi.MobileApp": return "Nequi";
            case "com.davivienda.daviplataapp": return "DaviPlata";
            case "co.com.bancolombia.personas.superapp": case "com.todo1.mobile": return "Bancolombia";
            default: return null;
        }
    }

    @Override public void onListenerConnected() {
        try {
            StatusBarNotification[] l = getActiveNotifications();
            if (l != null) for (StatusBarNotification n : l) onNotificationPosted(n);
        } catch (Exception e) { Log.e("MisFinanzas", "notificaciones", e); }
    }

    @Override public void onNotificationPosted(StatusBarNotification n) {
        if (n == null || banco(n.getPackageName()) == null) return;
        Notification x = n.getNotification();
        if ((x.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        final String banco = banco(n.getPackageName()), texto = texto(x.extras);
        final long fecha = n.getPostTime();
        final Context app = getApplicationContext();
        if (texto.isEmpty()) return;
        new Thread(() -> {
            try {
                Parser.Mov p = Parser.leerDe(banco, texto);
                String clave = "n:" + fecha + ":" + texto.hashCode();
                if (p != null) Registro.guardar(app, p, clave, fecha, texto, true);
                else if (Parser.tienePlata(texto)) Db.de(app).raro(clave, fecha, "[App " + banco + "] " + texto);
            } catch (Exception e) { Log.e("MisFinanzas", "notificacion", e); }
        }).start();
    }

    private static String texto(Bundle b) {
        if (b == null) return "";
        CharSequence t = b.getCharSequence(Notification.EXTRA_TITLE), c = b.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (c == null || c.length() == 0) c = b.getCharSequence(Notification.EXTRA_TEXT);
        String titulo = t == null ? "" : t.toString().trim(), cuerpo = c == null ? "" : c.toString().trim();
        return titulo.isEmpty() ? cuerpo : cuerpo.isEmpty() ? titulo : titulo + ". " + cuerpo;
    }
}
