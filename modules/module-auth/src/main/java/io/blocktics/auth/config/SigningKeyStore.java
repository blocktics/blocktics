package io.blocktics.auth.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** Carga claves RSA desde secret mounts. Nunca expone la privada a configuración pública. */
@Component
public class SigningKeyStore {
    private volatile String activeKid;
    private final Map<String, KeyMaterial> keys = new ConcurrentHashMap<>();
    private final Map<String, Instant> activatedAt = new ConcurrentHashMap<>();
    private final Clock clock;

    @Autowired
    public SigningKeyStore(JwtConfig config,
                           @Value("${jwt.private-key-path:}") String privateKeyPath,
                           @Value("${jwt.public-key-path:}") String publicKeyPath,
                           @Value("${jwt.private-key-base64:}") String privateKeyBase64,
                           @Value("${jwt.public-key-base64:}") String publicKeyBase64,
                           @Value("${jwt.allow-ephemeral-key:false}") boolean allowEphemeralKey) {
        this(config, privateKeyPath,
             ephemeralFallback(allowEphemeralKey, privateKeyPath, privateKeyBase64) ? "" : publicKeyPath,
             ephemeralFallback(allowEphemeralKey, privateKeyPath, privateKeyBase64)
                 ? generateEphemeralPrivateKeyBase64() : privateKeyBase64,
             ephemeralFallback(allowEphemeralKey, privateKeyPath, privateKeyBase64) ? "" : publicKeyBase64,
             Clock.systemUTC());
    }

    public SigningKeyStore(JwtConfig config, String privateKeyPath, String publicKeyPath,
                           String privateKeyBase64, String publicKeyBase64) {
        this(config, privateKeyPath, publicKeyPath, privateKeyBase64, publicKeyBase64, Clock.systemUTC());
    }

    private static boolean ephemeralFallback(boolean allowed, String privateKeyPath, String privateKeyBase64) {
        return allowed && isBlank(privateKeyPath) && isBlank(privateKeyBase64);
    }

    /**
     * Solo desarrollo ({@code jwt.allow-ephemeral-key=true}): genera una clave RSA en memoria
     * cuando no hay ninguna configurada. Los tokens dejan de ser válidos al reiniciar.
     * Nunca habilitar en staging/prod.
     */
    private static String generateEphemeralPrivateKeyBase64() {
        try {
            java.security.KeyPairGenerator generator = java.security.KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            org.slf4j.LoggerFactory.getLogger(SigningKeyStore.class).warn(
                "JWT: usando clave RSA EFÍMERA generada en memoria (jwt.allow-ephemeral-key=true). Solo para desarrollo.");
            return Base64.getEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("No se pudo generar la clave JWT efímera", e);
        }
    }

    public SigningKeyStore(JwtConfig config, String privateKeyPath, String publicKeyPath,
                           String privateKeyBase64, String publicKeyBase64, Clock clock) {
        this.clock = clock;
        this.activeKid = require(config.getActiveKid(), "jwt.active-kid");
        PrivateKey privateKey = loadPrivateKey(privateKeyPath, privateKeyBase64);
        PublicKey publicKey = isBlank(publicKeyPath) && isBlank(publicKeyBase64)
            ? derivePublicKey(privateKey) : loadPublicKey(publicKeyPath, publicKeyBase64);
        if (!(publicKey instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() < 2048) {
            throw new IllegalStateException("La clave JWT RSA debe tener al menos 2048 bits");
        }
        if (privateKey instanceof RSAPrivateCrtKey rsaPrivate
                && !rsaPrivate.getModulus().equals(((RSAPublicKey) publicKey).getModulus())) {
            throw new IllegalStateException("La clave pública JWT no corresponde a la privada activa");
        }
        keys.put(activeKid, new KeyMaterial(privateKey, publicKey));
        activatedAt.put(activeKid, clock.instant());
        loadPreviousPublicKeys(config.getPreviousPublicKeys());
    }

    public PrivateKey activePrivateKey() { return key(activeKid).privateKey(); }
    public String activeKid() { return activeKid; }
    public PublicKey publicKey(String kid) {
        return key(kid).publicKey();
    }

    /** Devuelve únicamente las claves públicas activas y de transición para JWKS. */
    public Map<String, PublicKey> publicKeys() {
        Map<String, PublicKey> publicKeys = new TreeMap<>();
        keys.forEach((kid, material) -> publicKeys.put(kid, material.publicKey()));
        return Collections.unmodifiableMap(new LinkedHashMap<>(publicKeys));
    }

    /** Prepara una clave sin convertirla en clave de firma. La clave privada no es retornable. */
    public synchronized void prepare(String kid, PrivateKey privateKey, PublicKey publicKey) {
        validateKid(kid);
        validateRsa(publicKey, "La clave pública JWT preparada debe ser RSA de al menos 2048 bits");
        if (privateKey == null) throw new IllegalArgumentException("La clave privada preparada es obligatoria");
        if (privateKey instanceof RSAPrivateCrtKey privateRsa
                && !privateRsa.getModulus().equals(((RSAPublicKey) publicKey).getModulus())) {
            throw new IllegalArgumentException("La clave preparada no corresponde a su pública");
        }
        if (keys.containsKey(kid)) throw new IllegalArgumentException("El kid JWT ya existe");
        keys.put(kid, new KeyMaterial(privateKey, publicKey));
    }

    /** Variante para secret mounts: acepta únicamente material PKCS#8/X.509 PEM o base64. */
    public synchronized void prepare(String kid, String privateMaterial, String publicMaterial) {
        PrivateKey privateKey = loadPrivateKey("", privateMaterial);
        PublicKey publicKey = loadPublicKey("", publicMaterial);
        prepare(kid, privateKey, publicKey);
    }

    /** Activa una clave ya preparada; los verificadores siguen aceptando las anteriores. */
    public synchronized void activate(String kid) {
        KeyMaterial material = key(kid);
        if (material.privateKey() == null) {
            throw new IllegalArgumentException("El kid JWT no tiene clave privada para firmar");
        }
        activeKid = kid;
        activatedAt.put(kid, clock.instant());
    }

    public synchronized Instant activatedAt(String kid) { return activatedAt.get(kid); }

    /** Retira explícitamente una clave de verificación; nunca permite retirar la activa. */
    public synchronized void retire(String kid) {
        if (activeKid.equals(kid)) throw new IllegalArgumentException("No se puede retirar el kid JWT activo");
        if (!keys.containsKey(kid)) throw new IllegalArgumentException("kid JWT desconocido");
        keys.remove(kid);
        activatedAt.remove(kid);
    }

    private KeyMaterial key(String kid) {
        KeyMaterial material = keys.get(kid);
        if (material == null) throw new IllegalArgumentException("kid JWT desconocido");
        return material;
    }

    private void loadPreviousPublicKeys(Map<String, String> configuredKeys) {
        if (configuredKeys == null) return;
        configuredKeys.forEach((kid, materialOrPath) -> {
            if (isBlank(kid) || !kid.matches("[A-Za-z0-9._-]{1,128}") || kid.equals(activeKid)) {
                throw new IllegalStateException("kid de clave pública anterior inválido");
            }
            PublicKey key = loadPublicKeyMaterial(materialOrPath);
            if (!(key instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() < 2048) {
                throw new IllegalStateException("La clave pública JWT anterior debe ser RSA de al menos 2048 bits");
            }
            keys.put(kid, new KeyMaterial(null, key));
        });
    }

    private static PublicKey loadPublicKeyMaterial(String materialOrPath) {
        try {
            if (isBlank(materialOrPath)) throw new IllegalStateException("Material de clave pública anterior vacío");
            String material = materialOrPath;
            try {
                Path path = Path.of(materialOrPath);
                if (Files.isRegularFile(path)) material = Files.readString(path);
            } catch (java.nio.file.InvalidPathException ignored) {
                // El valor puede ser PEM/base64 y no una ruta; se decodifica abajo.
            }
            return loadPublicKey("", material);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo cargar una clave pública JWT anterior", e);
        }
    }

    private static PrivateKey loadPrivateKey(String path, String base64) {
        try {
            byte[] encoded = decode(readMaterial(path, base64));
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(encoded));
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo cargar la clave privada RSA desde el secret mount", e);
        }
    }

    private static PublicKey loadPublicKey(String path, String base64) {
        try {
            byte[] encoded = decode(readMaterial(path, base64));
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(encoded));
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo cargar la clave pública RSA", e);
        }
    }

    private static PublicKey derivePublicKey(PrivateKey key) {
        try {
            RSAPrivateCrtKey rsa = (RSAPrivateCrtKey) key;
            return KeyFactory.getInstance("RSA").generatePublic(
                new RSAPublicKeySpec(rsa.getModulus(), rsa.getPublicExponent()));
        } catch (Exception e) {
            throw new IllegalStateException("La clave privada RSA no permite derivar su pública", e);
        }
    }

    private static byte[] decode(String material) {
        String pem = material.replaceAll("-----BEGIN [^-]+-----|-----END [^-]+-----|\\s", "");
        return Base64.getDecoder().decode(pem);
    }

    private static String readMaterial(String path, String base64) throws IOException {
        if (!isBlank(base64)) return base64;
        if (isBlank(path)) throw new IllegalStateException("Debe configurarse un secret mount para la clave JWT");
        return Files.readString(Path.of(path));
    }

    private static String require(String value, String name) {
        if (isBlank(value)) throw new IllegalStateException(name + " no configurado");
        return value;
    }
    private static boolean isBlank(String value) { return value == null || value.isBlank(); }

    private static void validateKid(String kid) {
        if (isBlank(kid) || !kid.matches("[A-Za-z0-9._-]{1,128}")) {
            throw new IllegalArgumentException("kid JWT inválido");
        }
    }

    private static void validateRsa(PublicKey publicKey, String message) {
        if (!(publicKey instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() < 2048) {
            throw new IllegalArgumentException(message);
        }
    }

    private record KeyMaterial(PrivateKey privateKey, PublicKey publicKey) { }
}
