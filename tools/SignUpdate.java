import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;
import java.util.stream.Collectors;

/** Emit a detached signature for the three canonical Yine APK digest lines. */
class SignUpdate {
    public static void main(String[] args) throws Exception {
        var rows = Files.readAllLines(Path.of(args[2]),StandardCharsets.US_ASCII);
        if (rows.size()!=3 || rows.stream().anyMatch(s ->
            !s.matches("[0-9a-f]{64}  Yine-[0-9]+\\.[0-9]+\\.[0-9]+-(arm64-v8a|armeabi-v7a|x86_64)\\.apk")))
            throw new IllegalArgumentException("Invalid release manifest");
        byte[] message = ("Yine Android updates v1\n" +
            rows.stream().sorted().collect(Collectors.joining("\n")) + "\n").getBytes(StandardCharsets.US_ASCII);
        char[] password = Files.readAllLines(Path.of(args[1])).get(0).toCharArray();
        try {
            var keys=KeyStore.getInstance("PKCS12");
            try (var stream=Files.newInputStream(Path.of(args[0]))) { keys.load(stream,password); }
            var signature=Signature.getInstance("SHA256withRSA");
            signature.initSign((PrivateKey)keys.getKey("yine-preview",password));
            signature.update(message);
            byte[] result=signature.sign();
            signature.initVerify(keys.getCertificate("yine-preview"));
            signature.update(message);
            if (!signature.verify(result)) throw new IllegalStateException("Invalid signature");
            System.out.println("# Yine-RSA-v1 " + Base64.getEncoder().encodeToString(result));
        } finally { Arrays.fill(password,'\0'); }
    }
}
