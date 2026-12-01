using System.ComponentModel;
using System.Diagnostics;
using System.Security;
using Microsoft.Win32;

namespace Yariu.Windows;

internal sealed class SettingsDialog : Form
{
    private const string StartupKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private const string StartupValue = "Yariu";
    private const string SourceUrl = "https://github.com/a-r-m-i-n/yariu";

    private readonly Button configureFirewall = new() { AutoSize = true, Text = "Configure Windows Firewall…" };
    private readonly Label firewallStatus = new() { AutoSize = true, MaximumSize = new Size(410, 0) };

    public event EventHandler? ConfigureFirewallRequested;

    public SettingsDialog()
    {
        SuspendLayout();
        Text = "Settings · Yariu";
        StartPosition = FormStartPosition.CenterParent;
        AutoScaleDimensions = new SizeF(96, 96);
        AutoScaleMode = AutoScaleMode.Dpi;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        MinimizeBox = false;
        ShowInTaskbar = false;
        ClientSize = new Size(465, 325);

        var content = new FlowLayoutPanel
        {
            Dock = DockStyle.Fill,
            AutoScroll = true,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            Padding = new Padding(16),
        };
        var startup = new CheckBox { AutoSize = true, Text = "Start Yariu when I sign in to Windows" };
        ConfigureStartupOption(startup);

        configureFirewall.Margin = new Padding(3, 12, 3, 3);
        configureFirewall.Click += (_, _) => ConfigureFirewallRequested?.Invoke(this, EventArgs.Empty);

        var about = new Label
        {
            AutoSize = true,
            Margin = new Padding(3, 12, 3, 3),
            MaximumSize = new Size(410, 0),
            Text = $"Yariu {Application.ProductVersion.Split('+')[0]} · Yet Another Remote Input Utility\n"
                + "Author: Armin (a-r-m-i-n)\nBased on Burble by Tom Vaucourt · GPL-3.0",
        };
        var source = new LinkLabel { AutoSize = true, Text = "Source code on GitHub" };
        source.LinkClicked += (_, _) => OpenSourceCode();
        var close = new Button { AutoSize = true, Text = "Close", DialogResult = DialogResult.Cancel };
        close.Margin = new Padding(3, 12, 3, 3);
        CancelButton = close;

        content.Controls.AddRange([startup, configureFirewall, firewallStatus, about, source, close]);
        Controls.Add(content);
        ResumeLayout(false);
    }

    public void SetFirewallStatus(string message, bool canConfigure)
    {
        firewallStatus.Text = message;
        configureFirewall.Enabled = canConfigure;
    }

    private void OpenSourceCode()
    {
        try
        {
            using var browser = Process.Start(new ProcessStartInfo { FileName = SourceUrl, UseShellExecute = true });
        }
        catch (Exception error) when (error is Win32Exception or InvalidOperationException)
        {
            MessageBox.Show(this, $"Could not open the source code link.\n\n{SourceUrl}", "Yariu",
                MessageBoxButtons.OK, MessageBoxIcon.Warning);
        }
    }

    private void ConfigureStartupOption(CheckBox option)
    {
        try
        {
            using var key = Registry.CurrentUser.OpenSubKey(StartupKey);
            option.Checked = key?.GetValue(StartupValue) is string;
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException or SecurityException)
        {
            option.Enabled = false;
            option.Text += " (unavailable)";
            return;
        }

        option.Click += (_, _) =>
        {
            try
            {
                if (option.Checked)
                {
                    using var key = Registry.CurrentUser.CreateSubKey(StartupKey);
                    key.SetValue(StartupValue, $"\"{Application.ExecutablePath}\"", RegistryValueKind.String);
                }
                else
                {
                    using var key = Registry.CurrentUser.OpenSubKey(StartupKey, writable: true);
                    key?.DeleteValue(StartupValue, throwOnMissingValue: false);
                }
            }
            catch (Exception error) when (error is IOException or UnauthorizedAccessException or SecurityException)
            {
                option.Checked = !option.Checked;
                MessageBox.Show(this, $"Could not change the Windows startup setting.\n\n{error.Message}", "Yariu",
                    MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
        };
    }
}
