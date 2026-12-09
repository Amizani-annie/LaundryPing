
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.util.Base64;

public class GenerateVapidKeys {

    private static byte[] to32Bytes(java.math.BigInteger value) {
        byte[] source = value.toByteArray();
        byte[] result = new byte[32];

        int length = Math.min(source.length, 32);
        System.arraycopy(source, source.length - length,
                         result, 32 - length, length);

        return result;
    }

    public static void main(String[] args) throws Exception {

        KeyPairGenerator generator =
                KeyPairGenerator.getInstance("EC");

        generator.initialize(
                new ECGenParameterSpec("secp256r1"));

        KeyPair pair = generator.generateKeyPair();

        ECPrivateKey privateKey =
                (ECPrivateKey) pair.getPrivate();

        ECPublicKey publicKey =
                (ECPublicKey) pair.getPublic();

        byte[] publicBytes = new byte[65];
        publicBytes[0] = 0x04;

        System.arraycopy(
                to32Bytes(publicKey.getW().getAffineX()),
                0, publicBytes, 1, 32);

        System.arraycopy(
                to32Bytes(publicKey.getW().getAffineY()),
                0, publicBytes, 33, 32);

        Base64.Encoder encoder =
                Base64.getUrlEncoder().withoutPadding();

        System.out.println("PUBLIC KEY:");
        System.out.println(encoder.encodeToString(publicBytes));

        System.out.println("\nPRIVATE KEY:");
        System.out.println(
                encoder.encodeToString(
                        to32Bytes(privateKey.getS())));
    }
}
