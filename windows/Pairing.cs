using System.Net;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using Microsoft.AspNetCore.WebUtilities;

namespace Burble.Windows;

internal sealed class Pairing
{
    public enum OfferStatus { None, Active, Redeemed, Expired }

    private static readonly TimeSpan OfferLifetime = TimeSpan.FromMinutes(3);
    private readonly Lock gate = new();
    private readonly string phoneFile;
    private byte[]? phoneHash;
    private byte[]? offerHash;
    private long offerStartedAt;
    private bool offerRedeemed;

    public Pairing(string directory)
    {
        phoneFile = Path.Combine(directory, "phone.sha256");
        phoneHash = ReadPhoneHash(phoneFile);
    }

    public bool HasPhone
    {
        get { lock (gate) return phoneHash is not null; }
    }

    public OfferStatus Status
    {
        get
        {
            lock (gate)
            {
                if (offerRedeemed) return OfferStatus.Redeemed;
                if (offerHash is null) return OfferStatus.None;
                return OfferIsActive() ? OfferStatus.Active : OfferStatus.Expired;
            }
        }
    }

    public string CreateOffer(IPAddress address, int port, X509Certificate2 identity) =>
        CreateOffer($"ip={address}&port={port}", identity);

    public string CreateBluetoothOffer(string address, X509Certificate2 identity) =>
        CreateOffer($"bt={Uri.EscapeDataString(address)}", identity);

    private string CreateOffer(string endpoint, X509Certificate2 identity)
    {
        string code = NewSecret();
        lock (gate)
        {
            offerHash = Hash(code);
            offerStartedAt = Environment.TickCount64;
            offerRedeemed = false;
        }

        string name = Uri.EscapeDataString(Environment.MachineName);
        string pin = identity.GetCertHashString(HashAlgorithmName.SHA256).ToLowerInvariant();
        return $"burble://pair/v1?{endpoint}&name={name}&pin={pin}&code={code}";
    }

    public string? RedeemOffer(string code)
    {
        lock (gate)
        {
            if (!OfferIsActive() || !Matches(offerHash, code)) return null;

            string key = NewSecret();
            byte[] hash = Hash(key);
            WriteAtomically(phoneFile, hash);
            phoneHash = hash;
            offerHash = null;
            offerRedeemed = true;
            return key;
        }
    }

    public bool IsAuthorized(string key)
    {
        lock (gate) return Matches(phoneHash, key);
    }

    public void CancelOffer()
    {
        lock (gate)
        {
            offerHash = null;
            offerRedeemed = false;
        }
    }

    public void ForgetPhone()
    {
        lock (gate)
        {
            File.Delete(phoneFile);
            phoneHash = null;
            offerHash = null;
            offerRedeemed = false;
        }
    }

    private bool OfferIsActive() =>
        offerHash is not null && Environment.TickCount64 - offerStartedAt < OfferLifetime.TotalMilliseconds;

    private static string NewSecret() => WebEncoders.Base64UrlEncode(RandomNumberGenerator.GetBytes(32));

    private static byte[] Hash(string secret) => SHA256.HashData(System.Text.Encoding.UTF8.GetBytes(secret));

    private static bool Matches(byte[]? hash, string secret) =>
        hash is not null && secret.Length == 43 && CryptographicOperations.FixedTimeEquals(hash, Hash(secret));

    private static byte[]? ReadPhoneHash(string path)
    {
        if (!File.Exists(path)) return null;
        byte[] bytes = File.ReadAllBytes(path);
        if (bytes.Length != 32) throw new IOException("Burble’s saved pairing is damaged.");
        return bytes;
    }

    public static X509Certificate2 LoadIdentity(string directory)
    {
        string path = Path.Combine(directory, "identity.dpapi");
        if (File.Exists(path))
        {
            byte[] unprotected = ProtectedData.Unprotect(File.ReadAllBytes(path), null, DataProtectionScope.CurrentUser);
            try
            {
                var saved = X509CertificateLoader.LoadPkcs12(unprotected, null, X509KeyStorageFlags.UserKeySet);
                if (saved.NotAfter > DateTime.Now) return saved;
                saved.Dispose();
            }
            finally
            {
                CryptographicOperations.ZeroMemory(unprotected);
            }
        }

        using var key = RSA.Create(2048);
        var request = new CertificateRequest("CN=Burble Windows", key, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
        request.CertificateExtensions.Add(new X509BasicConstraintsExtension(false, false, 0, true));
        request.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature, true));
        request.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension(new OidCollection
        {
            new Oid("1.3.6.1.5.5.7.3.1"), // TLS server authentication
        }, true));
        var now = DateTimeOffset.UtcNow;
        using var created = request.CreateSelfSigned(now.AddDays(-1), now.AddYears(5));
        byte[] pfx = created.Export(X509ContentType.Pkcs12);
        try
        {
            WriteAtomically(path, ProtectedData.Protect(pfx, null, DataProtectionScope.CurrentUser));
            // Schannel needs a key container when using this certificate as a TLS server.
            return X509CertificateLoader.LoadPkcs12(pfx, null, X509KeyStorageFlags.UserKeySet);
        }
        finally
        {
            CryptographicOperations.ZeroMemory(pfx);
        }
    }

    private static void WriteAtomically(string path, byte[] bytes)
    {
        string temporary = path + ".tmp";
        File.WriteAllBytes(temporary, bytes);
        File.Move(temporary, path, overwrite: true);
    }
}
