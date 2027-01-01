package co.misfinanzas;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    static final String[] CUENTAS = {"Bancolombia", "Nequi", "DaviPlata", "Efectivo"};
    static final String[] TABS = {"Inicio", "Movimientos", "Suscripciones", "Ajustes"};
    static final int VERDE = 0xFF1F9D6B, ROJO = 0xFFD9534F, AMBAR = 0xFFE0A030;
    static final Locale ES = new Locale("es", "CO");

    private Db db;
    private LinearLayout cuerpo, barra;
    private ScrollView scroll;
    private int tab = 0, mes = 0, fondo, tarjeta, tinta, suave;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        db = Db.de(this);
        if (b != null) tab = b.getInt("tab");
        boolean oscuro = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        fondo = oscuro ? 0xFF101413 : 0xFFF4F6F5;
        tarjeta = oscuro ? 0xFF1B211F : 0xFFFFFFFF;
        tinta = oscuro ? 0xFFEAF0ED : 0xFF17201C;
        suave = oscuro ? 0xFF9BA8A2 : 0xFF5F6D66;

        LinearLayout raiz = col();
        raiz.setBackgroundColor(fondo);
        scroll = new ScrollView(this);
        cuerpo = col();
        cuerpo.setPadding(dp(16), dp(12), dp(16), dp(24));
        scroll.addView(cuerpo);
        raiz.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        barra = fila();
        barra.setBackgroundColor(tarjeta);
        raiz.addView(barra, new LinearLayout.LayoutParams(-1, -2));
        setContentView(raiz);

        Avisos.programar(this);
        if (!Sms.permiso(this)) pedirPermisos();
        // Si el sistema corto el lector de notificaciones, lo vuelve a conectar.
        if (Notificaciones.permiso(this)) NotificationListenerService.requestRebind(new ComponentName(this, Notificaciones.class));
        pintar();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("tab", tab); }

    @Override protected void onResume() { super.onResume(); sincronizar(); }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { super.onRequestPermissionsResult(r, p, g); sincronizar(); }

    private void pedirPermisos() {
        List<String> p = new ArrayList<>();
        p.add(Manifest.permission.READ_SMS);
        p.add(Manifest.permission.RECEIVE_SMS);
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
        requestPermissions(p.toArray(new String[0]), 1);
    }

    private void sincronizar() {
        new Thread(() -> {
            try { Sms.sincronizar(getApplicationContext()); Avisos.suscripciones(getApplicationContext()); }
            catch (Exception e) { Log.e("MisFinanzas", "sync", e); }
            runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) pintar(); });
        }).start();
    }

    // ---------- pantallas ----------

    private void pintar() {
        cuerpo.removeAllViews();
        barra.removeAllViews();
        for (int i = 0; i < TABS.length; i++) {
            final int n = i;
            TextView t = txt(TABS[i], 12, i == tab ? VERDE : suave, i == tab);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(0, dp(18), 0, dp(18));
            t.setOnClickListener(v -> { tab = n; pintar(); scroll.scrollTo(0, 0); });
            barra.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        cuerpo.addView(txt(TABS[tab], 26, tinta, true));
        if (tab == 0) inicio(); else if (tab == 1) movimientos(); else if (tab == 2) suscripciones(); else ajustes();
    }

    private void inicio() {
        if (!Sms.permiso(this)) {
            LinearLayout c = tarjeta();
            c.addView(txt("Falta el permiso de SMS", 17, tinta, true));
            c.addView(txt("Sin él no puedo registrar tus compras solo. Los mensajes se leen aquí y no salen del teléfono. Si Android no te deja, abre los ajustes de la app, toca los tres puntos y elige Permitir ajustes restringidos.", 14, suave, false));
            c.addView(boton("Dar permiso", v -> pedirPermisos()));
            c.addView(enlace("Abrir ajustes de la app", v -> abrirAjustes()));
        }

        if (!Notificaciones.permiso(this) && db.cfgNum("sinNotif") == 0) {
            LinearLayout c = tarjeta();
            c.addView(txt("Leer avisos de tus bancos", 17, tinta, true));
            c.addView(txt("Registra lo que Nequi, Bancolombia y DaviPlata avisan por notificación y no por SMS. Android da acceso a todas las notificaciones, pero solo leo las de esas apps.", 14, suave, false));
            c.addView(boton("Activar", v -> abrirNotificaciones()));
            c.addView(enlace("Ahora no", v -> { db.cfg("sinNotif", 1); pintar(); }));
        }

        LinearLayout s = tarjeta();
        long total = 0;
        boolean alguna = false;
        for (String n : CUENTAS) if (db.tieneSaldo(n)) { total += db.saldo(n); alguna = true; }
        s.addView(txt("Saldo total estimado", 13, suave, false));
        s.addView(txt(alguna ? Avisos.plata(total) : "Sin configurar", 30, tinta, true));
        for (String n : CUENTAS) {
            boolean t = db.tieneSaldo(n);
            LinearLayout f = renglon(n, t ? Avisos.plata(db.saldo(n)) : "Poner saldo", t ? tinta : VERDE);
            f.setOnClickListener(v -> pedirMonto("Saldo actual de " + n, "Escribe lo que ves ahora en la cuenta. Desde aquí sumo y resto solo.",
                    db.tieneSaldo(n) ? db.saldo(n) : 0, m -> db.ponerSaldo(n, m)));
            s.addView(f);
        }

        long gastado = db.gastado(0), pres = db.cfgNum("presupuesto");
        LinearLayout p = tarjeta();
        p.addView(txt("Gastado en " + nombreMes(0), 13, suave, false));
        p.addView(txt(Avisos.plata(gastado), 30, tinta, true));
        if (pres > 0) {
            p.addView(progreso(gastado, pres, true));
            p.addView(txt(gastado <= pres ? "Te quedan " + Avisos.plata(pres - gastado) + " de " + Avisos.plata(pres)
                    : "Te pasaste " + Avisos.plata(gastado - pres) + " de " + Avisos.plata(pres), 14, gastado <= pres ? suave : ROJO, false));
        }
        p.addView(renglon("Ingresos", Avisos.plata(db.ingresado(0)), VERDE));
        p.addView(renglon("Mes pasado gastaste", Avisos.plata(db.gastado(-1)), tinta));
        p.addView(enlace(pres > 0 ? "Cambiar presupuesto" : "Poner presupuesto mensual", v ->
                pedirMonto("Presupuesto mensual", "Te aviso al 80 % y al 100 %. Pon 0 para quitarlo.", db.cfgNum("presupuesto"), m -> db.cfg("presupuesto", m))));

        LinearLayout k = tarjeta();
        k.addView(txt("Por categoría", 17, tinta, true));
        k.addView(txt("Toca una para ponerle límite.", 13, suave, false));
        boolean hay = false;
        for (String c : Parser.CATEGORIAS) {
            long g = db.gastadoEn(c, 0), tope = db.cfgNum("pres:" + c);
            if (g == 0 && tope == 0) continue;
            hay = true;
            LinearLayout f = col();
            f.addView(renglon(c, Avisos.plata(g) + (tope > 0 ? " / " + Avisos.plata(tope) : ""), tope > 0 && g > tope ? ROJO : tinta));
            f.addView(progreso(g, tope > 0 ? tope : Math.max(gastado, 1), tope > 0));
            f.setOnClickListener(v -> pedirMonto("Límite de " + c, "Pon 0 para quitarlo.", db.cfgNum("pres:" + c), m -> db.cfg("pres:" + c, m)));
            k.addView(f);
        }
        if (!hay) k.addView(txt("Todavía no hay gastos este mes.", 14, suave, false));

        List<Db.Sub> subs = db.subs();
        if (!subs.isEmpty()) {
            LinearLayout x = tarjeta();
            x.addView(txt("Próximos cobros", 17, tinta, true));
            for (int i = 0; i < Math.min(3, subs.size()); i++)
                x.addView(renglon(subs.get(i).nombre + " · " + Avisos.cuando(subs.get(i).proxima), Avisos.plata(subs.get(i).monto), tinta));
        }
        cuerpo.addView(boton("Agregar a mano", v -> manual()));
    }

    private void movimientos() {
        LinearLayout nav = fila();
        nav.addView(enlace("‹ Anterior", v -> { mes--; pintar(); }));
        TextView t = txt(nombreMes(mes), 15, tinta, true);
        t.setGravity(Gravity.CENTER);
        nav.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView sig = enlace("Siguiente ›", v -> { if (mes < 0) { mes++; pintar(); } });
        if (mes == 0) sig.setVisibility(View.INVISIBLE);
        nav.addView(sig);
        cuerpo.addView(nav);
        cuerpo.addView(boton("Agregar a mano", v -> manual()));

        List<Db.Mov> l = db.movs("fecha>=" + Db.inicioMes(mes) + " AND fecha<" + Db.inicioMes(mes + 1), null, 500);
        if (l.isEmpty()) { cuerpo.addView(txt("No hay movimientos en este mes.", 15, suave, false)); return; }
        String dia = "";
        LinearLayout c = null;
        for (Db.Mov m : l) {
            String d = fecha("EEEE d 'de' MMMM", m.fecha);
            if (!d.equals(dia)) { dia = d; c = tarjeta(); c.addView(txt(d, 13, suave, true)); }
            LinearLayout f = col();
            String valor = m.tipo == Parser.RECHAZADO ? Avisos.plata(m.monto) : (m.tipo == Parser.INGRESO ? "+" : "-") + Avisos.plata(m.monto);
            f.addView(renglon(m.comercio, valor, m.tipo == Parser.RECHAZADO || m.interno ? suave : m.tipo == Parser.INGRESO ? VERDE : tinta));
            f.addView(txt(m.banco + " · " + fecha("h:mm a", m.fecha) + " · " + (m.tipo == Parser.RECHAZADO ? "No pasó, sin saldo"
                    : m.interno ? "Entre mis cuentas" : m.categoria), 12, suave, false));
            f.setOnClickListener(v -> editar(m));
            c.addView(f);
        }
    }

    private void editar(Db.Mov m) {
        List<String> op = new ArrayList<>();
        List<Runnable> ac = new ArrayList<>();
        if (m.esGasto()) { op.add("Cambiar categoría"); ac.add(() -> elegirCategoria(m)); }
        op.add("Cambiar nombre");
        ac.add(() -> {
            EditText e = campo("Nombre", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setText(m.comercio);
            formulario("Cambiar nombre", () -> {
                String n = e.getText().toString().trim();
                if (n.isEmpty()) return "Escribe un nombre";
                db.nombre(m.id, n);
                return null;
            }, e);
        });
        if (m.tipo == Parser.INGRESO || m.tipo == Parser.TRANSFERENCIA) {
            op.add(m.interno ? "No es entre mis cuentas" : "Es entre mis cuentas (no cuenta como gasto)");
            ac.add(() -> { db.interno(m.id, !m.interno); pintar(); });
        }
        if (m.texto != null) { op.add("Ver mensaje original"); ac.add(() -> mensaje("Mensaje original", m.texto)); }
        op.add("Eliminar");
        ac.add(() -> new AlertDialog.Builder(this).setMessage("¿Eliminar " + m.comercio + " por " + Avisos.plata(m.monto) + "?")
                .setPositiveButton("Eliminar", (d, w) -> { db.borrar(m.id); pintar(); }).setNegativeButton("Cancelar", null).show());
        new AlertDialog.Builder(this).setTitle(m.comercio).setItems(op.toArray(new String[0]), (d, i) -> ac.get(i).run()).show();
    }

    private void elegirCategoria(Db.Mov m) {
        new AlertDialog.Builder(this).setTitle("Categoría de " + m.comercio)
                .setItems(Parser.CATEGORIAS, (d, i) -> { db.categoria(m, Parser.CATEGORIAS[i]); pintar(); }).show();
    }

    private void manual() {
        Spinner tipo = lista("Gasto", "Ingreso"), cuenta = lista("Efectivo", "Bancolombia", "Nequi", "DaviPlata"), cat = lista(Parser.CATEGORIAS);
        EditText monto = campo("Valor", InputType.TYPE_CLASS_PHONE), nombre = campo("¿En qué?", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        formulario("Agregar movimiento", () -> {
            long v = Parser.monto(monto.getText().toString());
            if (v <= 0) return "Escribe el valor";
            boolean ing = tipo.getSelectedItemPosition() == 1;
            String n = nombre.getText().toString().trim();
            long ahora = System.currentTimeMillis();
            db.agregar("manual:" + ahora, ahora, ing ? Parser.INGRESO : Parser.GASTO, cuenta.getSelectedItem().toString(), v,
                    n.isEmpty() ? (ing ? "Ingreso" : "Gasto") : n, ing ? "Ingreso" : cat.getSelectedItem().toString(), null, false);
            return null;
        }, tipo, monto, nombre, cuenta, cat);
    }

    private void suscripciones() {
        List<Db.Sub> l = db.subs();
        double alMes = 0;
        for (Db.Sub s : l) alMes += s.monto / (double) Math.max(1, s.meses);
        LinearLayout r = tarjeta();
        r.addView(txt("Pagas al mes", 13, suave, false));
        r.addView(txt(Avisos.plata(Math.round(alMes)), 30, tinta, true));

        for (Db.Sub s : db.sugerencias()) {
            LinearLayout c = tarjeta();
            c.addView(txt("¿Es una suscripción?", 13, AMBAR, true));
            c.addView(renglon(s.nombre, Avisos.plata(s.monto), tinta));
            c.addView(txt("Próximo cobro calculado: " + fecha("d 'de' MMMM", s.proxima), 13, suave, false));
            c.addView(boton("Sí, avísame", v -> formSub(s)));
            c.addView(enlace("No es suscripción", v -> { db.cfg("nosub:" + s.nombre, 1); pintar(); }));
        }
        for (Db.Sub s : l) {
            LinearLayout c = tarjeta();
            c.addView(renglon(s.nombre, Avisos.plata(s.monto), tinta));
            int d = Avisos.dias(s.proxima);
            c.addView(txt((d < 0 ? "Se vencía " : "Se cobra ") + Avisos.cuando(s.proxima) + " · " + fecha("d 'de' MMMM", s.proxima)
                    + (s.meses == 12 ? " · anual" : " · mensual") + (d < 0 ? ". No he visto el cobro." : ""), 13, d <= s.aviso ? AMBAR : suave, false));
            c.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(s.nombre).setItems(new String[]{"Editar", "Eliminar"}, (q, i) -> {
                if (i == 0) formSub(s); else { db.borrarSub(s.id); pintar(); }
            }).show());
        }
        cuerpo.addView(boton("Agregar suscripción", v -> {
            Db.Sub s = new Db.Sub();
            s.nombre = ""; s.meses = 1; s.aviso = 3; s.proxima = Db.sumarMeses(System.currentTimeMillis(), 1);
            formSub(s);
        }));
    }

    private void formSub(Db.Sub s) {
        EditText n = campo("Nombre", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS), m = campo("Valor", InputType.TYPE_CLASS_PHONE),
                a = campo("Avisar cuántos días antes", InputType.TYPE_CLASS_NUMBER);
        n.setText(s.nombre);
        if (s.monto > 0) m.setText(Avisos.plata(s.monto).substring(1));
        a.setText(String.valueOf(s.aviso));
        Spinner cada = lista("Cada mes", "Cada año");
        cada.setSelection(s.meses == 12 ? 1 : 0);
        final long[] f = {s.proxima};
        TextView dia = enlace("", null);
        dia.setText("Próximo cobro: " + fecha("d 'de' MMMM 'de' yyyy", f[0]) + " (cambiar)");
        dia.setOnClickListener(v -> {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(f[0]);
            new DatePickerDialog(this, (p, y, mo, d) -> {
                Calendar k = Calendar.getInstance();
                k.set(y, mo, d, 12, 0, 0);
                f[0] = k.getTimeInMillis();
                dia.setText("Próximo cobro: " + fecha("d 'de' MMMM 'de' yyyy", f[0]) + " (cambiar)");
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
        });
        formulario("Suscripción", () -> {
            long v = Parser.monto(m.getText().toString());
            if (n.getText().toString().trim().isEmpty()) return "Escribe el nombre";
            if (v <= 0) return "Escribe el valor";
            String av = a.getText().toString();
            s.nombre = n.getText().toString().trim(); s.monto = v; s.proxima = f[0];
            s.meses = cada.getSelectedItemPosition() == 1 ? 12 : 1;
            s.aviso = av.isEmpty() || av.length() > 2 ? 3 : Integer.parseInt(av);
            db.guardar(s);
            return null;
        }, n, m, cada, dia, a);
    }

    private void ajustes() {
        LinearLayout x = tarjeta();
        x.addView(txt("Para que no se cierre en tu POCO", 17, tinta, true));
        x.addView(txt("Abre los ajustes de la app, activa Inicio automático y pon Ahorro de batería en Sin restricciones. Si no aparecen compras, revisa también en Otros permisos que los SMS de servicio estén permitidos.", 14, suave, false));
        x.addView(boton("Abrir ajustes de la app", v -> abrirAjustes()));

        LinearLayout n = tarjeta();
        n.addView(txt("Notificaciones de bancos: " + (Notificaciones.permiso(this) ? "activadas" : "desactivadas"), 17, tinta, true));
        n.addView(txt("Busca Mis Finanzas en la lista y cambia el acceso cuando quieras.", 14, suave, false));
        n.addView(boton("Abrir acceso a notificaciones", v -> abrirNotificaciones()));

        List<String> raros = db.raros();
        LinearLayout r = tarjeta();
        r.addView(txt("Mensajes sin entender: " + raros.size(), 17, tinta, true));
        r.addView(txt("Avisos del banco con plata que no supe leer. Sirven para enseñarle a la app.", 14, suave, false));
        if (!raros.isEmpty()) r.addView(enlace("Ver mensajes", v -> mensaje("Sin entender", TextUtils.join("\n\n———\n\n", raros))));

        LinearLayout e = tarjeta();
        e.addView(txt("Copia de tus datos", 17, tinta, true));
        e.addView(txt("Guarda tus movimientos en un archivo CSV que abre en Excel. Todo vive solo en este teléfono: si desinstalas la app, se borra.", 14, suave, false));
        e.addView(boton("Exportar CSV", v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv").putExtra(Intent.EXTRA_TITLE, "mis-finanzas.csv");
            startActivityForResult(i, 7);
        }));
    }

    @Override protected void onActivityResult(int r, int ok, Intent i) {
        super.onActivityResult(r, ok, i);
        if (r != 7 || ok != RESULT_OK || i == null || i.getData() == null) return;
        String[] tipos = {"", "Gasto", "Ingreso", "Transferencia", "Retiro", "Rechazado"};
        StringBuilder s = new StringBuilder("\uFEFFFecha;Tipo;Cuenta;Valor;Nombre;Categoria;Entre mis cuentas\n");
        for (Db.Mov m : db.movs("1=1", null, 100000))
            s.append(fecha("yyyy-MM-dd HH:mm", m.fecha)).append(';').append(tipos[m.tipo]).append(';').append(m.banco).append(';')
                    .append(m.monto / 100).append(';').append(csv(m.comercio)).append(';').append(m.categoria).append(';').append(m.interno ? "Si" : "No").append('\n');
        try (OutputStream o = getContentResolver().openOutputStream(i.getData())) {
            o.write(s.toString().getBytes(StandardCharsets.UTF_8));
            Toast.makeText(this, "Copia guardada", Toast.LENGTH_SHORT).show();
        } catch (Exception e) { Toast.makeText(this, "No se pudo guardar", Toast.LENGTH_LONG).show(); }
    }

    /** Evita que un nombre rompa las columnas o se ejecute como formula en Excel. */
    private static String csv(String s) {
        s = s.replace("\"", "\"\"");
        return "\"" + (s.matches("(?s)^[=+@-].*") ? "'" : "") + s + "\"";
    }

    private void abrirNotificaciones() { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }

    private void abrirAjustes() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    // ---------- piezas ----------

    interface Guardar { String intentar(); }
    interface ConMonto { void usar(long centavos); }

    /** Formulario que solo se cierra si los datos estan bien. */
    private void formulario(String titulo, Guardar g, View... campos) {
        LinearLayout c = col();
        c.setPadding(dp(24), dp(8), dp(24), 0);
        for (View v : campos) c.addView(v, new LinearLayout.LayoutParams(-1, -2));
        ScrollView s = new ScrollView(this);
        s.addView(c);
        AlertDialog d = new AlertDialog.Builder(this).setTitle(titulo).setView(s).setPositiveButton("Guardar", null).setNegativeButton("Cancelar", null).create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String error = g.intentar();
            if (error != null) { Toast.makeText(this, error, Toast.LENGTH_SHORT).show(); return; }
            d.dismiss();
            pintar();
        });
    }

    private void pedirMonto(String titulo, String ayuda, long actual, ConMonto r) {
        EditText e = campo("Valor", InputType.TYPE_CLASS_PHONE);
        if (actual > 0) e.setText(Avisos.plata(actual).substring(1));
        e.selectAll();
        formulario(titulo, () -> {
            long v = Parser.monto(e.getText().toString());
            if (v < 0) return "Escribe un valor";
            r.usar(v);
            return null;
        }, txt(ayuda, 14, suave, false), e);
    }

    private void mensaje(String t, String m) {
        AlertDialog d = new AlertDialog.Builder(this).setTitle(t).setMessage(m).setPositiveButton("Cerrar", null).create();
        d.show();
        TextView v = d.findViewById(android.R.id.message);
        if (v != null) v.setTextIsSelectable(true);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private LinearLayout col() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }

    private LinearLayout fila() { LinearLayout l = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); return l; }

    private GradientDrawable forma(int color, int radio) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radio));
        return g;
    }

    private LinearLayout tarjeta() {
        LinearLayout l = col();
        l.setBackground(forma(tarjeta, 18));
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        cuerpo.addView(l, p);
        return l;
    }

    private TextView txt(String s, int sp, int color, boolean fuerte) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (fuerte) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout renglon(String izq, String der, int color) {
        LinearLayout f = fila();
        f.setPadding(0, dp(10), 0, dp(2));
        TextView a = txt(izq, 15, tinta, false);
        a.setMaxLines(2);
        a.setEllipsize(TextUtils.TruncateAt.END);
        a.setPadding(0, 0, dp(12), 0);
        f.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
        f.addView(txt(der, 15, color, true));
        return f;
    }

    private View progreso(long v, long max, boolean limite) {
        LinearLayout f = fila();
        f.setBackground(forma((suave & 0xFFFFFF) | 0x33000000, 4));
        float p = Math.max(0f, Math.min(1f, v / (float) max));
        View lleno = new View(this);
        lleno.setBackground(forma(limite && v > max ? ROJO : limite && p >= 0.8f ? AMBAR : VERDE, 4));
        f.addView(lleno, new LinearLayout.LayoutParams(0, dp(7), p));
        f.addView(new View(this), new LinearLayout.LayoutParams(0, dp(7), 1 - p));
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(-1, dp(7));
        m.topMargin = dp(6);
        m.bottomMargin = dp(6);
        f.setLayoutParams(m);
        return f;
    }

    private TextView boton(String s, View.OnClickListener c) {
        TextView t = txt(s, 15, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(forma(0xFF187D55, 14));
        t.setPadding(dp(16), dp(14), dp(16), dp(14));
        t.setOnClickListener(c);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        t.setLayoutParams(p);
        return t;
    }

    private TextView enlace(String s, View.OnClickListener c) {
        TextView t = txt(s, 14, VERDE, true);
        t.setPadding(0, dp(14), 0, dp(10));
        t.setOnClickListener(c);
        return t;
    }

    private EditText campo(String pista, int tipo) {
        EditText e = new EditText(this);
        e.setHint(pista);
        e.setInputType(tipo);
        return e;
    }

    private Spinner lista(String... op) {
        Spinner s = new Spinner(this);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, op));
        return s;
    }

    private static String fecha(String patron, long f) { return new SimpleDateFormat(patron, ES).format(new Date(f)); }

    private static String nombreMes(int d) { return fecha("MMMM yyyy", Db.inicioMes(d)); }
}
