package com.movify.backend.servicios.simulacion;

/**
 * Perfil de velocidad de una ruta simulada: el vehículo arranca suave, frena antes de cada giro (más mientras más
 * cerrado), acelera al salir de él y frena al llegar. La velocidad que elige el conductor es la de crucero.
 *
 * Cómo se usa: los "metros virtuales" son los metros a velocidad de crucero. Con el factor f(s) ∈ (0, 1] de cada
 * punto, u(s) = ∫ ds / f(s). La fórmula de siempre (marca + velocidad × tiempo) avanza en metros virtuales y aquí
 * se pasan a metros reales. Así pausar, reanudar, cambiar la velocidad o la ruta funcionan igual que antes y la
 * app calcula el MISMO punto (perfil-velocidad.ts hace exactamente estas cuentas).
 */
public final class PerfilVelocidad {

    /** Cada cuántos metros se muestrea la ruta. */
    static final double PASO_M = 2;
    /** Antes y después de un giro se frena/acelera en esta distancia. */
    static final double RAMPA_GIRO_M = 35;
    /** Arranque desde 20 % y frenado final hasta 15 % de la velocidad de crucero. */
    static final double ARRANQUE_M = 40;
    static final double FRENADO_M = 45;
    static final double MIN_ARRANQUE = 0.2;
    static final double MIN_FRENADO = 0.15;
    /** Para medir el giro en una esquina se mira la calle 12 m antes y 12 m después. */
    static final double MIRAR_GIRO_M = 12;

    private final double largo;
    private final double[] factor;
    /** virtual[j] = metros virtuales hasta la muestra j (j × PASO_M, la última es el largo). */
    private final double[] virtual;

    public PerfilVelocidad(RutaSimulada ruta) {
        largo = ruta.largo();
        int n = largo <= 0 ? 1 : (int) Math.ceil(largo / PASO_M) + 1;
        factor = new double[n];
        virtual = new double[n];
        for (int j = 0; j < n; j++) {
            double s = muestra(j);
            double arranque = MIN_ARRANQUE + (1 - MIN_ARRANQUE) * Math.min(1, s / ARRANQUE_M);
            double frenado = MIN_FRENADO + (1 - MIN_FRENADO) * Math.min(1, (largo - s) / FRENADO_M);
            factor[j] = Math.min(1, Math.min(arranque, frenado));
        }
        // Giros: en cada vértice interior se mide cuánto cambia el rumbo y se frena alrededor
        for (int i = 1; i < ruta.vertices() - 1; i++) {
            double c = ruta.acumuladoEn(i);
            if (c < 1 || c > largo - 1) continue;
            RutaSimulada.Posicion antes = ruta.en(c - MIRAR_GIRO_M);
            RutaSimulada.Posicion aqui = ruta.en(c);
            RutaSimulada.Posicion despues = ruta.en(c + MIRAR_GIRO_M);
            double giro = diferencia(
                    RutaSimulada.rumbo(antes.lat(), antes.lng(), aqui.lat(), aqui.lng()),
                    RutaSimulada.rumbo(aqui.lat(), aqui.lng(), despues.lat(), despues.lng()));
            double k = factorGiro(giro);
            if (k >= 1) continue;
            int desde = Math.max(0, (int) Math.floor((c - RAMPA_GIRO_M) / PASO_M));
            int hasta = Math.min(n - 1, (int) Math.ceil((c + RAMPA_GIRO_M) / PASO_M));
            for (int j = desde; j <= hasta; j++) {
                double d = Math.abs(muestra(j) - c);
                if (d >= RAMPA_GIRO_M) continue;
                factor[j] = Math.min(factor[j], k + (1 - k) * d / RAMPA_GIRO_M);
            }
        }
        // Metros virtuales acumulados (trapecios)
        for (int j = 1; j < n; j++) {
            double ds = muestra(j) - muestra(j - 1);
            virtual[j] = virtual[j - 1] + ds * (1 / factor[j - 1] + 1 / factor[j]) / 2;
        }
    }

    /** Cuánto se frena según el giro (grados): recto no frena; una vuelta en U, a 30 %. */
    static double factorGiro(double giro) {
        if (giro < 25) return 1;
        if (giro < 60) return 0.6;
        if (giro < 120) return 0.4;
        return 0.3;
    }

    /** Diferencia entre dos rumbos (0–180°). */
    static double diferencia(double a, double b) {
        return Math.abs(((b - a + 540) % 360) - 180);
    }

    public double largo() {
        return largo;
    }

    /** Largo de la ruta en metros virtuales (≥ largo real). */
    public double largoVirtual() {
        return virtual[virtual.length - 1];
    }

    /** Metros reales → virtuales. */
    public double aVirtual(double s) {
        if (virtual.length == 1) return 0;
        double x = Math.max(0, Math.min(largo, s));
        int j = Math.min(virtual.length - 2, (int) Math.floor(x / PASO_M));
        double a = muestra(j), b = muestra(j + 1);
        double t = b - a <= 0 ? 0 : (x - a) / (b - a);
        return virtual[j] + (virtual[j + 1] - virtual[j]) * t;
    }

    /** Metros virtuales → reales (búsqueda binaria). */
    public double aReal(double u) {
        if (virtual.length == 1) return 0;
        double x = Math.max(0, Math.min(largoVirtual(), u));
        int lo = 0, hi = virtual.length - 1;
        if (x >= virtual[hi]) return largo;
        while (hi - lo > 1) {
            int m = (lo + hi) >>> 1;
            if (virtual[m] <= x) lo = m;
            else hi = m;
        }
        double t = virtual[hi] - virtual[lo] <= 0 ? 0 : (x - virtual[lo]) / (virtual[hi] - virtual[lo]);
        return muestra(lo) + (muestra(hi) - muestra(lo)) * t;
    }

    /** Fracción de la velocidad de crucero en ese punto (0,15–1). */
    public double factorEn(double s) {
        if (factor.length == 1) return factor[0];
        double x = Math.max(0, Math.min(largo, s));
        int j = Math.min(factor.length - 2, (int) Math.floor(x / PASO_M));
        double a = muestra(j), b = muestra(j + 1);
        double t = b - a <= 0 ? 0 : (x - a) / (b - a);
        return factor[j] + (factor[j + 1] - factor[j]) * t;
    }

    private double muestra(int j) {
        return Math.min(j * PASO_M, largo);
    }
}
