package co.misfinanzas;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;

/** Lee los SMS de los bancos desde la bandeja. Se puede repetir sin duplicar nada. */
class Sms {
    /** Subir este numero cuando el lector aprenda formatos nuevos: relee los ultimos 4 meses. */
    private static final int LECTOR = 3;

    static boolean permiso(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    static synchronized int sincronizar(Context c) {
        if (!permiso(c)) return 0;
        Db db = Db.de(c);
        long ahora = System.currentTimeMillis(), ultima = db.cfgNum("ultima");
        long desde = ultima == 0 || db.cfgNum("lector") < LECTOR ? ahora - 120 * Db.DIA : ultima - 2 * Db.DIA;
        int nuevos = 0;
        try (Cursor q = c.getContentResolver().query(Uri.parse("content://sms/inbox"), new String[]{"address", "body", "date"},
                "date>?", new String[]{String.valueOf(desde)}, "date ASC")) {
            if (q == null) return 0;
            while (q.moveToNext()) {
                String de = q.getString(0), texto = q.getString(1);
                long fecha = q.getLong(2);
                if (texto == null || Parser.banco(de, texto) == null) continue;
                String clave = fecha + ":" + texto.hashCode();
                Parser.Mov p = Parser.leer(de, texto);
                if (p == null) {
                    if (Parser.pareceMovimiento(de, texto)) db.raro(clave, fecha, texto);
                    continue;
                }
                db.noEsRaro(clave);
                if (Registro.guardar(c, p, clave, fecha, texto, false)) nuevos++;
            }
        }
        db.cfg("ultima", ahora);
        db.cfg("lector", LECTOR);
        return nuevos;
    }
}
