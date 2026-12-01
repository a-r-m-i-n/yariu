using System.Security;
using Microsoft.Win32;

namespace Yariu.Windows;

internal sealed class SettingsDialog : Form
{
    private const string StartupKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private const string StartupValue = "Yariu";
    private readonly Button configureFirewall = new() { AutoSize = true, Text = "Configure firewall…" };
    private readonly Label firewallStatus = new() { AutoSize = true, MaximumSize = new Size(300, 0) };
    private readonly Font heading;
    private readonly Font sectionHeading;

    public event EventHandler? ConfigureFirewallRequested;

    public SettingsDialog(FileTransfers files)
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
        ClientSize = new Size(600, 465);
        heading = new Font(Font.FontFamily, 20, FontStyle.Bold);
        sectionHeading = new Font(Font, FontStyle.Bold);

        var layout = new TableLayoutPanel
        {
            ColumnCount = 1, RowCount = 2, Dock = DockStyle.Fill, Padding = new Padding(20),
        };
        layout.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        layout.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        var scroll = new Panel { Dock = DockStyle.Fill, AutoScroll = true, Margin = Padding.Empty };
        var content = new TableLayoutPanel
        {
            ColumnCount = 1, Dock = DockStyle.Top, AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink,
        };
        content.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        scroll.Controls.Add(content);

        var startup = new CheckBox { AutoSize = true, AccessibleName = "Start Yariu when I sign in to Windows" };
        ConfigureStartupOption(startup);

        configureFirewall.Click += (_, _) => ConfigureFirewallRequested?.Invoke(this, EventArgs.Empty);

        var folder = new TextBox
        {
            AccessibleName = "Destination folder", ReadOnly = true, Dock = DockStyle.Fill, Text = files.Destination,
        };
        var chooseFolder = new Button { AutoSize = true, Text = "Choose folder…" };
        chooseFolder.Click += (_, _) =>
        {
            using var picker = new FolderBrowserDialog
            {
                Description = "Choose where Yariu saves received files",
                UseDescriptionForTitle = true,
                SelectedPath = files.Destination,
            };
            if (picker.ShowDialog(this) != DialogResult.OK) return;
            try
            {
                files.SetDestination(picker.SelectedPath);
                folder.Text = files.Destination;
            }
            catch (Exception error) when (FileTransfers.IsFileError(error))
            {
                MessageBox.Show(this, $"Could not set the folder for received files.\n\n{error.Message}", "Yariu",
                    MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
        };

        var notifications = new CheckBox
        {
            AutoSize = true,
            AccessibleName = "Show notifications for received files",
            Checked = files.NotificationsEnabled,
        };
        notifications.Click += (_, _) =>
        {
            try { files.SetNotificationsEnabled(notifications.Checked); }
            catch (Exception error) when (FileTransfers.IsFileError(error))
            {
                notifications.Checked = files.NotificationsEnabled;
                MessageBox.Show(this, $"Could not save the notification setting.\n\n{error.Message}", "Yariu",
                    MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
        };

        AddHeading("Settings", heading, new Padding(0, 0, 0, 12));
        AddHeading("Startup", sectionHeading, new Padding(0, 0, 0, 6));
        AddCard("Start with Windows", new Label { AutoSize = true, Text = "Start Yariu when I sign in." }, startup);
        AddHeading("File transfers", sectionHeading, new Padding(0, 10, 0, 6));
        AddCard("Destination folder", folder, chooseFolder);
        AddCard("File notifications", new Label { AutoSize = true, Text = "Show a notification when files arrive." }, notifications);
        AddHeading("Local network", sectionHeading, new Padding(0, 10, 0, 6));
        AddCard("Windows Defender Firewall", firewallStatus, configureFirewall);

        var close = new Button
        {
            AutoSize = true, Text = "Close", DialogResult = DialogResult.Cancel,
            Anchor = AnchorStyles.Right, Margin = new Padding(0, 12, 0, 0), MinimumSize = new Size(88, 36),
        };
        CancelButton = close;
        layout.Controls.Add(scroll, 0, 0);
        layout.Controls.Add(close, 0, 1);
        Controls.Add(layout);
        ResumeLayout(false);

        void AddHeading(string text, Font font, Padding margin) =>
            AddRow(new Label { Text = text, AutoSize = true, Font = font, Margin = margin });

        void AddCard(string title, Control detail, Control action)
        {
            var card = new TableLayoutPanel
            {
                ColumnCount = 2, RowCount = 2, Dock = DockStyle.Fill, AutoSize = true,
                BackColor = SystemColors.Window, Margin = new Padding(0, 0, 0, 6), Padding = new Padding(12, 8, 12, 8),
            };
            card.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
            card.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));
            card.RowStyles.Add(new RowStyle(SizeType.AutoSize));
            card.RowStyles.Add(new RowStyle(SizeType.AutoSize));
            card.Controls.Add(new Label { Text = title, AutoSize = true, Font = sectionHeading }, 0, 0);
            card.Controls.Add(detail, 0, 1);
            action.Anchor = AnchorStyles.Right;
            action.Margin = new Padding(12, 0, 0, 0);
            if (action is Button) action.MinimumSize = new Size(0, 36);
            card.Controls.Add(action, 1, 0);
            card.SetRowSpan(action, 2);
            AddRow(card);
        }

        void AddRow(Control row)
        {
            int index = content.RowCount++;
            content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
            content.Controls.Add(row, 0, index);
        }
    }

    protected override void Dispose(bool disposing)
    {
        base.Dispose(disposing);
        if (!disposing) return;
        heading?.Dispose();
        sectionHeading?.Dispose();
    }

    public void SetFirewallStatus(string message, bool canConfigure)
    {
        firewallStatus.Text = message;
        configureFirewall.Enabled = canConfigure;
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
