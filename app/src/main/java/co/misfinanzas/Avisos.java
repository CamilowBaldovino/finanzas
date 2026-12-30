package co.misfinanzas;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

class Avisos {
    static String plata(long centavos) {
        return (centavos < 0 ? "-$" : "$") + String.format(Locale.GERMANY, "%,d", Math.round(Math.abs(centavos) / 100.0));
    }

    static int dias(long fecha) { return (int) Math.round((medianoche(fecha) - medianoche(System.currentTimeMillis())) / (double) Db.DIA); }

    private static long medianoche(long f) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(f);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static String cuando(long f) {
        int d = dias(f);
        return d == 0 ? "hoy" : d == 1 ? "mañana" : d > 1 ? "en " + d + " días" : d == -1 ? "ayer" : "hace " + (-d) + " días";
    }

    static void mostrar(Context c, int id, String titulo, String texto) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager n = c.getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel("avisos", "Gastos y vencimientos", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent abrir = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        n.notify(id, new Notification.Builder(c, "avisos").setSmallIcon(R.drawable.aviso).setColor(0xFF1F9D6B)
                .setContentTitle(titulo).setContentText(texto).setStyle(new Notification.BigTextStyle().bigText(texto))
                .setContentIntent(abrir).setAutoCancel(true).build());
    }

    static void movimiento(Context c, long id) {
        Db db = Db.de(c);
        java.util.List<Db.Mov> l = db.movs("id=" + id, null, 1);
        if (l.isEmpty() || !l.get(0).esGasto()) return;
        Db.Mov m = l.get(0);
        long pres = db.cfgNum("presupuesto"), gastado = db.gastado(0);
        String extra = pres <= 0 ? "Llevas " + plata(gastado) + " este mes"
                : gastado <= pres ? "Te quedan " + plata(pres - gastado) + " del presupuesto"
                : "Te pasaste " + plata(gastado - pres) + " del presupuesto";
        mostrar(c, 1000 + (int) (id % 100000), plata(m.monto) + " · " + m.comercio, m.categoria + ". " + extra);
        limite(c, db, "presupuesto", "el presupuesto del mes", gastado, 1);
        limite(c, db, "pres:" + m.categoria, m.categoria, db.gastadoEn(m.categoria, 0), 2 + Math.abs(m.categoria.hashCode() % 90));
    }

    /** Avisa una sola vez por mes al 80 % y otra al 100 %. */
    private static void limite(Context c, Db db, String clave, String nombre, long gastado, int id) {
        long tope = db.cfgNum(clave);
        if (tope <= 0) return;
        int nivel = gastado >= tope ? 100 : gastado * 100 >= tope * 80 ? 80 : 0;
        String k = "aviso:" + clave + ":" + Db.inicioMes(0);
        if (nivel == 0 || db.cfgNum(k) >= nivel) return;
        db.cfg(k, nivel);
        mostrar(c, id, nivel == 100 ? "Llegaste al límite" : "Vas en el 80 %", "En " + nombre + ": " + plata(gastado) + " de " + plata(tope) + ".");
    }

    static void suscripciones(Context c) {
        Db db = Db.de(c);
        String hoy = new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date());
        for (Db.Sub s : db.subs()) {
            int d = dias(s.proxima);
            if (d < -5) { // paso la fecha y no llego el cobro: sigue con el proximo periodo
                while (dias(s.proxima) < 0) s.proxima = Db.sumarMeses(s.proxima, Math.max(1, s.meses));
                db.guardar(s);
                d = dias(s.proxima);
            }
            String k = "avisosub:" + s.id;
            if (d < 0 || d > s.aviso || hoy.equals(db.cfg(k))) continue;
            db.cfg(k, hoy);
            mostrar(c, 200000 + (int) s.id, s.nombre + " se cobra " + cuando(s.proxima), "Ten listos " + plata(s.monto) + ", o cancélala antes si ya no la usas.");
        }
    }

    static void programar(Context c) {
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 9); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0);
        if (k.getTimeInMillis() <= System.currentTimeMillis()) k.add(Calendar.DAY_OF_MONTH, 1);
        PendingIntent p = PendingIntent.getBroadcast(c, 1, new Intent(c, DiarioReceiver.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, k.getTimeInMillis(), p);
    }
}
