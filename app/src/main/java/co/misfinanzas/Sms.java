package co.misfinanzas;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;

/** Lee los SMS de los bancos desde la bandeja. Se puede repetir sin duplicar nada. */
class Sms {
    /** Subir este numero cuando el lector aprenda formatos nuevos: relee los ultimos 4 meses. */
    private static final int LECTOR = 2;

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
                String cat = p.tipo == Parser.RETIRO ? "Retiro" : db.categoriaDe(p.comercio, p.tipo);
                long id = db.agregar(clave, fecha, p.tipo, p.banco, p.centavos, p.comercio, cat, texto, p.tipo == Parser.RETIRO);
                if (id < 0) continue;
                nuevos++;
                if (p.tipo == Parser.RETIRO)
                    db.agregar(clave + ":e", fecha, Parser.INGRESO, "Efectivo", p.centavos, "Retiro de " + p.banco, "Retiro", texto, true);
                db.emparejar(id);
                if (p.tipo == Parser.GASTO) db.pagoDeSub(p.comercio, fecha, p.centavos);
                if (ahora - fecha < 15 * 60000L) Avisos.movimiento(c, id);
            }
        }
        db.cfg("ultima", ahora);
        db.cfg("lector", LECTOR);
        return nuevos;
    }
}
