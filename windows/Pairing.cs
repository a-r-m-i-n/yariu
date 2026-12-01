using System.Net;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text.Json;
using Microsoft.AspNetCore.WebUtilities;

namespace Yariu.Windows;

internal sealed class Pairing
{
    public enum OfferStatus { None, Active, Redeemed, Expired }

    [Flags]
    public enum Links { None = 0, LocalNetwork = 1, Bluetooth = 2 }

    public sealed record PhoneInfo(Guid Id, string Name, Links Connections, bool Legacy);

    internal sealed class Phone
    {
        private readonly CancellationTokenSource revocation = new();

        public Phone(Guid id)
        {
            Id = id;
            Revoked = revocation.Token;
        }

        public Guid Id { get; }
        public CancellationToken Revoked { get; }

        public void Revoke() => revocation.Cancel();
    }

    private sealed record SavedPhone(Guid Id, string Name, string Hash, Links Connections = Links.None, bool Legacy = true);
    private sealed record Credential(Phone Phone, string Name, Links Connections, byte[] Hash, bool Legacy);

    private static readonly TimeSpan OfferLifetime = TimeSpan.FromMinutes(3);
    private readonly Lock gate = new();
    private readonly string phonesFile;
    private Credential[] phones;
    private byte[]? offerHash;
    private Links offerLink;
    private long offerStartedAt;
    private bool offerRedeemed;

    public Pairing(string directory)
    {
        phonesFile = Path.Combine(directory, "phones.json");
        string legacyFile = Path.Combine(directory, "phone.sha256");
        if (File.Exists(phonesFile))
        {
            phones = ReadPhones(phonesFile);
        }
        else if (File.Exists(legacyFile))
        {
            byte[] hash = File.ReadAllBytes(legacyFile);
            if (hash.Length != 32) throw new IOException("Yariu’s saved pairing is damaged.");
            phones = [new Credential(new Phone(Guid.NewGuid()), "Previously paired device", Links.None, hash, Legacy: true)];
            SavePhones(phones);
        }
        else
        {
            phones = [];
        }
        if (File.Exists(legacyFile)) File.Delete(legacyFile);
    }

    public PhoneInfo[] Phones
    {
        get
        {
            lock (gate) return phones.Select(entry =>
                new PhoneInfo(entry.Phone.Id, entry.Name switch
                {
                    "Previously paired phone" when entry.Legacy => "Previously paired device",
                    "Android phone" or "Android device" => "Device",
                    _ => entry.Name,
                }, entry.Connections, entry.Legacy)).ToArray();
        }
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

    public string? CreateOffer(IPAddress address, int port, X509Certificate2 identity) =>
        CreateOffer($"ip={address}&port={port}", identity, Links.LocalNetwork);

    public string? CreateBluetoothOffer(string address, X509Certificate2 identity) =>
        CreateOffer($"bt={Uri.EscapeDataString(address)}", identity, Links.Bluetooth);

    private string? CreateOffer(string endpoint, X509Certificate2 identity, Links connection)
    {
        string code = NewSecret();
        lock (gate)
        {
            if (offerRedeemed) return null;
            offerHash = Hash(code);
            offerLink = connection;
            offerStartedAt = Environment.TickCount64;
        }

        string name = Uri.EscapeDataString(Environment.MachineName);
        string pin = identity.GetCertHashString(HashAlgorithmName.SHA256).ToLowerInvariant();
        return $"yariu://pair/v1?{endpoint}&name={name}&pin={pin}&code={code}";
    }

    public string? RedeemOffer(string code, string existingKey, string name)
    {
        lock (gate)
        {
            if (!OfferIsActive() || !Matches(offerHash, code)) return null;

            var existing = FindCredential(existingKey);
            string key = existing is null ? NewSecret() : existingKey;
            string deviceName = ReadName(name) ?? existing?.Name ?? "Device";
            if (existing is null)
            {
                var next = new Credential(new Phone(Guid.NewGuid()), deviceName, offerLink, Hash(key), Legacy: false);
                SavePhones([.. phones, next]);
            }
            else if (existing.Name != deviceName || !existing.Connections.HasFlag(offerLink))
            {
                // Keep the credential and its revocation token when refreshing a connection.
                var updated = existing with { Name = deviceName, Connections = existing.Connections | offerLink };
                SavePhones(phones.Select(entry => entry == existing ? updated : entry).ToArray());
            }
            offerHash = null;
            offerRedeemed = true;
            return key;
        }
    }

    public Phone? Authorize(string key)
    {
        lock (gate) return FindCredential(key)?.Phone;
    }

    // Report a redemption that won the race with a request to cancel or refresh the code.
    public bool CancelOffer()
    {
        lock (gate)
        {
            bool redeemed = offerRedeemed;
            offerHash = null;
            offerRedeemed = false;
            return redeemed;
        }
    }

    public void ForgetPhone(Guid id)
    {
        lock (gate)
        {
            var removed = phones.FirstOrDefault(entry => entry.Phone.Id == id);
            if (removed is null) return;
            SavePhones(phones.Where(entry => entry != removed).ToArray());
            removed.Phone.Revoke();
        }
    }

    private bool OfferIsActive() =>
        offerHash is not null && Environment.TickCount64 - offerStartedAt < OfferLifetime.TotalMilliseconds;

    private static string NewSecret() => WebEncoders.Base64UrlEncode(RandomNumberGenerator.GetBytes(32));

    private static byte[] Hash(string secret) => SHA256.HashData(System.Text.Encoding.UTF8.GetBytes(secret));

    private static bool Matches(byte[]? hash, string secret) =>
        hash is not null && secret.Length == 43 && CryptographicOperations.FixedTimeEquals(hash, Hash(secret));

    private Credential? FindCredential(string key)
    {
        if (key.Length != 43) return null;
        byte[] hash = Hash(key);
        return phones.FirstOrDefault(entry => CryptographicOperations.FixedTimeEquals(entry.Hash, hash));
    }

    private static string? ReadName(string encoded)
    {
        if (encoded.Length > 768) return null;
        string name = Uri.UnescapeDataString(encoded).Trim();
        return name.Length is > 0 and <= 64 && !name.Any(char.IsControl) ? name : null;
    }

    private static Credential[] ReadPhones(string path)
    {
        var saved = JsonSerializer.Deserialize<SavedPhone[]>(File.ReadAllBytes(path));
        if (saved is null || saved.Any(entry => entry is null || entry.Id == Guid.Empty ||
            string.IsNullOrWhiteSpace(entry.Name) || entry.Hash is not { Length: 64 }) ||
            saved.Select(entry => entry.Id).Distinct().Count() != saved.Length)
            throw new IOException("Yariu’s saved pairings are damaged.");
        return saved.Select(entry => new Credential(
            new Phone(entry.Id), entry.Name, entry.Connections, Convert.FromHexString(entry.Hash), entry.Legacy)).ToArray();
    }

    private void SavePhones(Credential[] list)
    {
        var saved = list.Select(entry => new SavedPhone(
            entry.Phone.Id, entry.Name, Convert.ToHexString(entry.Hash), entry.Connections, entry.Legacy)).ToArray();
        WriteAtomically(phonesFile, JsonSerializer.SerializeToUtf8Bytes(saved));
        phones = list;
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
        var request = new CertificateRequest("CN=Yariu Windows", key, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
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
