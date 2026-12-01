using System.ComponentModel;
using System.Diagnostics;
using System.Globalization;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;

namespace Yariu.Windows;

internal static class ReceiverFirewall
{
    private const int Tcp = 6;
    private const int Inbound = 1;
    private const int Allow = 1;
    private const int PrivateProfile = 2;
    private const int FileNotFound = unchecked((int)0x80070002);
    private const int ElevationCanceled = 1223;

    public static async Task<string?> EnsureAsync(int port, CancellationToken stopping)
    {
        string portText = port.ToString(CultureInfo.InvariantCulture);
        try
        {
            string executable = Application.ExecutablePath;
            string pathId = Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(executable.ToUpperInvariant())))[..12];
            string name = $"Yariu local network ({pathId})";
            object policy = Activator.CreateInstance(Type.GetTypeFromProgID("HNetCfg.FwPolicy2", throwOnError: true)!)!;
            if (HasLocalNetworkAccess(policy, executable, port)) return null;

            object? rule = FindRule(policy, name);
            if (rule is not null && !HasExpectedScope(rule, executable))
                return "Yariu's firewall rule is disabled or has been changed. Check it in Windows Defender Firewall.";

            var command = new ProcessStartInfo
            {
                FileName = Path.Combine(Environment.SystemDirectory, "netsh.exe"),
                UseShellExecute = true,
                Verb = "runas",
                WindowStyle = ProcessWindowStyle.Hidden,
            };
            foreach (string argument in new[] { "advfirewall", "firewall", rule is null ? "add" : "set", "rule", $"name={name}" })
                command.ArgumentList.Add(argument);

            if (rule is null)
            {
                foreach (string argument in new[]
                {
                    "dir=in", "action=allow", $"program={executable}", "protocol=TCP",
                    "profile=private", "remoteip=LocalSubnet", "enable=yes", "edge=no",
                })
                    command.ArgumentList.Add(argument);
            }
            else
            {
                // Update only the port of the existing Yariu rule when the receiver changes ports.
                foreach (string argument in new[] { "dir=in", $"program={executable}", "profile=private", "protocol=TCP", "new" })
                    command.ArgumentList.Add(argument);
            }
            command.ArgumentList.Add($"localport={portText}");

            stopping.ThrowIfCancellationRequested();
            using var process = Process.Start(command) ?? throw new InvalidOperationException("Could not start netsh.");
            await process.WaitForExitAsync(stopping);
            // Windows can add its own rule while the approval prompts are open.
            if (HasLocalNetworkAccess(policy, executable, port)) return null;
            Debug.WriteLine($"Windows Firewall setup did not grant access (netsh exit code {process.ExitCode}).");
        }
        catch (Win32Exception error) when (error.NativeErrorCode == ElevationCanceled)
        {
            return "Firewall approval was canceled. Try again in Settings, or pair over Bluetooth.";
        }
        catch (Exception error) when (error is not OperationCanceledException)
        {
            Debug.WriteLine(error);
        }

        return $"Could not configure Windows Defender Firewall for TCP port {portText}. Try again in Settings, or pair over Bluetooth.";
    }

    private static object? FindRule(object policy, string name)
    {
        try { return ((dynamic)policy).Rules.Item(name); }
        catch (COMException error) when (error.HResult == FileNotFound) { return null; }
    }

    private static bool HasLocalNetworkAccess(object policy, string executable, int port)
    {
        foreach (object firewallRule in ((dynamic)policy).Rules)
        {
            dynamic rule = firewallRule;
            if (!IsInboundTcpAllow(firewallRule, executable)
                || ((int)rule.Profiles & PrivateProfile) == 0
                || !string.IsNullOrEmpty((string?)rule.ServiceName)
                || (string?)rule.LocalAddresses != "*"
                || (string?)rule.RemotePorts != "*") continue;

            var remoteAddresses = (string?)rule.RemoteAddresses;
            if (remoteAddresses != "*" && !string.Equals(remoteAddresses, "LocalSubnet", StringComparison.OrdinalIgnoreCase))
                continue;

            foreach (string entry in ((string?)rule.LocalPorts ?? "").Split(','))
            {
                if (entry.Trim() == "*" || int.TryParse(entry, out int single) && single == port) return true;
                string[] range = entry.Split('-', 2);
                if (range.Length == 2 && int.TryParse(range[0], out int first) && int.TryParse(range[1], out int last)
                    && first <= port && port <= last) return true;
            }
        }
        return false;
    }

    private static bool IsInboundTcpAllow(object firewallRule, string executable)
    {
        dynamic rule = firewallRule;
        if (!(bool)rule.Enabled || (int)rule.Direction != Inbound || (int)rule.Action != Allow
            || (int)rule.Protocol != Tcp || (string?)rule.ApplicationName is not { Length: > 0 } path) return false;
        return string.Equals(Environment.ExpandEnvironmentVariables(path), executable, StringComparison.OrdinalIgnoreCase);
    }

    private static bool HasExpectedScope(object firewallRule, string executable)
    {
        dynamic rule = firewallRule;
        return IsInboundTcpAllow(firewallRule, executable) && (int)rule.Profiles == PrivateProfile
            && !(bool)rule.EdgeTraversal && (int)rule.EdgeTraversalOptions == 0
            && string.Equals((string?)rule.RemoteAddresses, "LocalSubnet", StringComparison.OrdinalIgnoreCase);
    }
}
