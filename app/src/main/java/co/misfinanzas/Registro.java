package co.misfinanzas;

import android.content.Context;

/** Unico punto de entrada de movimientos automaticos: evita contar dos veces lo que llega por SMS y por notificacion. */
class Registro {
    static synchronized boolean guardar(Context c, Parser.Mov p, String clave, long fecha, String texto, boolean notificacion) {
        Db db = Db.de(c);
        if (db.existe(clave) || (notificacion && db.repetida(texto, fecha))) return false;
        String cat = p.tipo == Parser.RETIRO ? "Retiro" : db.categoriaDe(p.comercio, p.tipo);
        long gemelo = db.gemelo(p.banco, p.tipo, p.centavos, fecha, !notificacion);
        if (gemelo > 0) {
            if (!notificacion) db.confirmar(gemelo, clave, p.comercio, cat, texto);
            return false;
        }
        long id = db.agregar(clave, fecha, p.tipo, p.banco, p.centavos, p.comercio, cat, texto, p.tipo == Parser.RETIRO);
        if (id < 0) return false;
        if (p.tipo == Parser.RETIRO)
            db.agregar(clave + ":e", fecha, Parser.INGRESO, "Efectivo", p.centavos, "Retiro de " + p.banco, "Retiro", texto, true);
        db.emparejar(id);
        if (p.tipo == Parser.GASTO) db.pagoDeSub(p.comercio, fecha, p.centavos);
        if (System.currentTimeMillis() - fecha < 15 * 60000L) Avisos.movimiento(c, id);
        return true;
    }
}
