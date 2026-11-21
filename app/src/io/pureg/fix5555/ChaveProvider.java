package io.pureg.fix5555;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Permite que a shell do {@code adb} (UID 2000) ou {@code root} (UID 0) importe a chave
 * {@code adbkey} em formato PEM diretamente para a aplicação, sem expor nunca o segredo em leituras.
 *
 * <ul>
 *   <li>Escrever: {@code adb exec-in content write --uri content://io.pureg.fix5555.chave/adbkey < ~/.android/adbkey}</li>
 *   <li>Consultar: {@code adb shell content query --uri content://io.pureg.fix5555.chave/adbkey}</li>
 *   <li>Apagar: {@code adb shell content delete --uri content://io.pureg.fix5555.chave/adbkey}</li>
 * </ul>
 */
public class ChaveProvider extends ContentProvider {
    private static final String TAG = "PureGFix5555";
    private static final int SHELL_UID = 2000;
    private static final String SEGMENTO = "adbkey";

    @Override public boolean onCreate() {
        return true;
    }

    private static void validarChamada(Uri uri) throws FileNotFoundException {
        int uid = Binder.getCallingUid();
        if (uid != SHELL_UID && uid != 0) {
            throw new SecurityException("Apenas o adb pode gerir a chave");
        }
        if (uri == null || !SEGMENTO.equals(uri.getLastPathSegment())) {
            throw new FileNotFoundException("URI inválido; utilize content://io.pureg.fix5555.chave/adbkey");
        }
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        validarChamada(uri);
        if (mode == null || !mode.contains("w")) {
            throw new FileNotFoundException("Apenas escrita suportada");
        }
        Context ctx = getContext();
        if (ctx == null) throw new FileNotFoundException("Contexto indisponível");
        File dir = ctx.getFilesDir();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new FileNotFoundException("Não foi possível criar " + dir);
        }
        File temp = new File(dir, ".adbkey.pem");
        try {
            return ParcelFileDescriptor.open(
                    temp,
                    ParcelFileDescriptor.MODE_WRITE_ONLY
                            | ParcelFileDescriptor.MODE_CREATE
                            | ParcelFileDescriptor.MODE_TRUNCATE,
                    new Handler(Looper.getMainLooper()),
                    err -> {
                        try {
                            if (temp.isFile() && temp.length() > 0 && temp.length() <= 32768) {
                                byte[] bytes = Files.readAllBytes(temp.toPath());
                                CofreChaves.importarPem(ctx, bytes);
                                Log.i(TAG, "Chave adbkey importada com sucesso via ChaveProvider.");
                            } else {
                                Log.w(TAG, "Importação ignorada: ficheiro vazio ou demasiado grande.");
                            }
                        } catch (IOException e) {
                            Log.e(TAG, "Falha ao importar adbkey: " + e.getMessage());
                        } finally {
                            temp.delete();
                        }
                    });
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        try {
            validarChamada(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        Context ctx = getContext();
        if (ctx == null) return null;
        File priv = new File(ctx.getFilesDir(), "adbkey");
        boolean presente = CofreChaves.existe(ctx);
        MatrixCursor cursor = new MatrixCursor(new String[]{"presente", "origem", "impressao", "modificado"});
        cursor.addRow(new Object[]{
                presente ? 1 : 0,
                CofreChaves.origem(ctx),
                CofreChaves.impressaoCurta(ctx),
                priv.isFile() ? priv.lastModified() : 0L
        });
        return cursor;
    }

    @Override public int delete(Uri uri, String selection, String[] args) {
        try {
            validarChamada(uri);
        } catch (FileNotFoundException e) {
            return 0;
        }
        Context ctx = getContext();
        if (ctx == null) return 0;
        boolean existia = CofreChaves.existe(ctx);
        CofreChaves.apagar(ctx);
        return existia ? 1 : 0;
    }

    @Override public String getType(Uri uri) {
        return null;
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        int uid = Binder.getCallingUid();
        if (uid != SHELL_UID && uid != 0) throw new SecurityException("Apenas o adb pode gerir a chave");
        return null;
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        int uid = Binder.getCallingUid();
        if (uid != SHELL_UID && uid != 0) throw new SecurityException("Apenas o adb pode gerir a chave");
        return 0;
    }
}
