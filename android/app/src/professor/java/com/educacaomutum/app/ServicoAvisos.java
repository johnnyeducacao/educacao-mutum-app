package com.educacaomutum.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;

import com.educacaomutum.twa.R;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/**
 * Recebe os avisos enviados pela Secretaria.
 * Com o app fechado, o próprio Firebase mostra a notificação (canal "avisos").
 * Com o app aberto, ou para mensagens só de dados, a notificação é montada aqui.
 */
public class ServicoAvisos extends FirebaseMessagingService {

    @Override
    public void onMessageReceived(RemoteMessage msg) {
        Map<String, String> dados = msg.getData();
        String titulo = msg.getNotification() != null ? msg.getNotification().getTitle() : dados.get("titulo");
        String texto = msg.getNotification() != null ? msg.getNotification().getBody() : dados.get("texto");
        String avisoId = dados.get("avisoId");
        if (titulo == null) titulo = "Educação Mutum";
        if (texto == null) texto = "Você tem um novo aviso da Secretaria.";

        MainActivity.criarCanal(this);

        Intent abrir = new Intent(this, MainActivity.class);
        abrir.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (avisoId != null) abrir.putExtra("avisoId", avisoId);
        int codigo = avisoId != null ? avisoId.hashCode() : (int) System.currentTimeMillis();
        PendingIntent pi = PendingIntent.getActivity(this, codigo, abrir,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, MainActivity.CANAL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_notificacao)
                .setColor(0xFF00339A)
                .setContentTitle(titulo)
                .setContentText(texto)
                .setStyle(new Notification.BigTextStyle().bigText(texto))
                .setAutoCancel(true)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);

        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(codigo, b.build());
    }

    @Override
    public void onNewToken(String token) {
        // O app web busca o token atualizado (AndroidApp.obterToken) toda vez que é aberto.
        getSharedPreferences("educacao_mutum", MODE_PRIVATE).edit().putString("token", token).apply();
    }
}
