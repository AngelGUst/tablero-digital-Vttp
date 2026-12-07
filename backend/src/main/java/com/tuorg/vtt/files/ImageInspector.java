package com.tuorg.vtt.files;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.springframework.http.HttpStatus;

import com.tuorg.vtt.auth.ApiException;

/**
 * Identifica la imagen por su contenido (firma binaria), no por el nombre ni el Content-Type que declara el cliente,
 * y lee sus dimensiones SIN decodificar los píxeles (evita bombas de descompresión). SVG queda fuera a propósito:
 * puede llevar scripts.
 */
final class ImageInspector {

    record Info(String mime, String ext, int width, int height) {}

    static final int MAX_SIDE = 8192;
    static final long MAX_PIXELS = 40_000_000L;

    private ImageInspector() {}

    static Info inspect(byte[] b) {
        Info info;
        if (startsWith(b, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) info = viaImageIO(b, "png", "image/png");
        else if (startsWith(b, 0xFF, 0xD8, 0xFF)) info = viaImageIO(b, "jpeg", "image/jpeg");
        else if (ascii(b, 0, "GIF87a") || ascii(b, 0, "GIF89a")) info = viaImageIO(b, "gif", "image/gif");
        else if (ascii(b, 0, "RIFF") && ascii(b, 8, "WEBP")) info = webp(b);
        else throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
                    "Formato no soportado. Usa PNG, JPEG, WebP o GIF.");
        if (info.width() <= 0 || info.height() <= 0 || info.width() > MAX_SIDE || info.height() > MAX_SIDE
                || (long) info.width() * info.height() > MAX_PIXELS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_TOO_LARGE",
                    "La imagen supera el tamaño permitido (" + MAX_SIDE + " px por lado).");
        }
        return info;
    }

    private static Info viaImageIO(byte[] b, String format, String mime) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(b))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
            while (readers.hasNext()) {
                ImageReader r = readers.next();
                try {
                    r.setInput(in, true, true);
                    return new Info(mime, format.equals("jpeg") ? "jpg" : format, r.getWidth(0), r.getHeight(0));
                } catch (IOException | RuntimeException ex) {
                    // probar el siguiente lector
                } finally {
                    r.dispose();
                }
            }
        } catch (IOException ex) {
            // cae al error de abajo
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "El archivo no es una imagen válida.");
    }

    private static Info webp(byte[] b) {
        if (b.length < 30) throw invalid();
        if (ascii(b, 12, "VP8 ")) { // con pérdida
            return new Info("image/webp", "webp", le16(b, 26) & 0x3FFF, le16(b, 28) & 0x3FFF);
        }
        if (ascii(b, 12, "VP8L")) { // sin pérdida
            int w = 1 + (((b[22] & 0x3F) << 8) | (b[21] & 0xFF));
            int h = 1 + (((b[24] & 0x0F) << 10) | ((b[23] & 0xFF) << 2) | ((b[22] & 0xC0) >> 6));
            return new Info("image/webp", "webp", w, h);
        }
        if (ascii(b, 12, "VP8X")) { // extendido
            return new Info("image/webp", "webp", 1 + le24(b, 24), 1 + le24(b, 27));
        }
        throw invalid();
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "El archivo no es una imagen válida.");
    }

    private static int le16(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8); }
    private static int le24(byte[] b, int o) { return le16(b, o) | ((b[o + 2] & 0xFF) << 16); }

    private static boolean startsWith(byte[] b, int... sig) {
        if (b.length < sig.length) return false;
        for (int i = 0; i < sig.length; i++) if ((b[i] & 0xFF) != sig[i]) return false;
        return true;
    }

    private static boolean ascii(byte[] b, int off, String s) {
        byte[] t = s.getBytes(StandardCharsets.US_ASCII);
        if (b.length < off + t.length) return false;
        for (int i = 0; i < t.length; i++) if (b[off + i] != t[i]) return false;
        return true;
    }
}
