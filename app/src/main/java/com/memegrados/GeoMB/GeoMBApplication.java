package com.memegrados.GeoMB;

import android.app.Application;

import com.google.firebase.messaging.FirebaseMessaging;

/** Contexto global de la app: le da a {@link RealtimeRepository} (y a cualquier otra clase sin
 *  Context propio) un Context de aplicación para registrar telemetría, e instala la captura de
 *  excepciones no manejadas al arrancar. */
public class GeoMBApplication extends Application {

    private static volatile GeoMBApplication instancia;

    public static GeoMBApplication get() { return instancia; }

    @Override
    public void onCreate() {
        super.onCreate();
        Rendimiento.marcarInicio();
        instancia = this;
        try { Backend.deviceId = DeviceUtils.idDispositivo(this); } catch (Exception ignore) {}   // X-Device-ID (bloqueos)
        Telemetria.instalarCapturaErrores(this);
        Blindaje.instalar(this);
        Idiomas.migrarACurados(this);   // fr/pt/de/it/ja/ko/zh: de traducción automática a recursos propios
        CacheVoz.limpiarVersionesViejas(this);   // audios de voz de una versión anterior (sin normalizar)   // excepciones en UI/hilos de fondo: se registran sin cerrar la app
        // Alertas de proximidad de unidades guardadas: pide el token FCM actual (cubre el caso
        // en que onNewToken() no se dispare en esta ejecución, p. ej. el token ya existía de
        // antes) y re-declara al backend el estado completo de alertas activas -- ver
        // AlertasBackend.resincronizarTodo(). Idempotente y asíncrono: no bloquea el arranque ni
        // se le muestra nada al usuario si falla (solo queda registrado en Telemetria).
        FirebaseMessaging.getInstance().getToken()
                .addOnSuccessListener(token -> AlertasBackend.registrarToken(this, token));
        AlertasBackend.resincronizarTodo(this);
        // El SDK de AdMob (MobileAds.initialize()) NO se inicializa aquí: primero hay que pedir
        // consentimiento (GDPR/UK/US, vía UMP) desde una Activity -- ver MainActivity.gestionarConsentimientoAds().
        // Precarga en segundo plano (hilo de baja prioridad, ver GtfsRepository) los datos que usa
        // el Planificador (lineas.json/mexibus.json/sublíneas), para que el primer "Trazar" no
        // tenga que parsearlos en frío. Cualquier error se registra sin tumbar la app (ver
        // GtfsRepository.precargar()); no hay callback porque aquí nadie espera el resultado.
        // El grafo del planificador NO se arma aquí: en gama baja competía por el procesador con la carga
        // del mapa y del feed. Lo arma MapFragment cuando las unidades ya están en el mapa, o el propio
        // primer "Trazar" si llega antes (ver Planificador.precalentar).
        GtfsRepository.precargar(this, () -> Rendimiento.hito("Datos de líneas listos"));
    }
}
