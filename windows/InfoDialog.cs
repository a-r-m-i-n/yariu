using System.ComponentModel;
using System.Diagnostics;

namespace Yariu.Windows;

internal sealed class InfoDialog : Form
{
    private const string SourceUrl = "https://github.com/a-r-m-i-n/yariu";
    private readonly Bitmap logo;
    private readonly Font heading;

    public InfoDialog(Icon appIcon)
    {
        SuspendLayout();
        Text = "Info · Yariu";
        Icon = appIcon;
        StartPosition = FormStartPosition.CenterParent;
        AutoScaleDimensions = new SizeF(96, 96);
        AutoScaleMode = AutoScaleMode.Dpi;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        MinimizeBox = false;
        ShowInTaskbar = false;
        ClientSize = new Size(430, 270);

        logo = appIcon.ToBitmap();
        heading = new Font(Font.FontFamily, 16, FontStyle.Bold);
        var content = new TableLayoutPanel
        {
            ColumnCount = 2, RowCount = 6, Dock = DockStyle.Fill, Padding = new Padding(16),
        };
        content.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));
        content.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        content.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        content.RowStyles.Add(new RowStyle(SizeType.AutoSize));

        var picture = new PictureBox
        {
            Image = logo, Size = new Size(48, 48), SizeMode = PictureBoxSizeMode.Zoom, Margin = new Padding(0, 3, 16, 0),
        };
        // The larger font adds more leading text padding than the body font.
        var title = new Label { Text = "Yariu", Font = heading, AutoSize = true, Margin = new Padding(1, 0, 3, 0) };
        var subtitle = new Label { Text = "Yet Another Remote Input Utility", AutoSize = true };
        var version = new Label { Text = $"Version: {Application.ProductVersion.Split('+')[0]}", AutoSize = true };
        var credits = new Label
        {
            Text = "Author: Armin Vieweg\nBased on Burble by Tom Vaucourt\nLicense: GPL-3.0",
            AutoSize = true, Margin = new Padding(3, 16, 3, 8),
        };
        var linkColor = SystemInformation.HighContrast ? SystemColors.HotTrack
            : BackColor.GetBrightness() < 0.5f ? Color.FromArgb(0xFF, 0x8A, 0x80)
            : Color.FromArgb(0x93, 0x00, 0x00);
        var source = new LinkLabel
        {
            AutoSize = true, Text = "Source code on GitHub",
            LinkColor = linkColor, ActiveLinkColor = linkColor, VisitedLinkColor = linkColor,
        };
        source.LinkClicked += (_, _) => OpenSourceCode();
        var close = new Button
        {
            AutoSize = true, Text = "Close", DialogResult = DialogResult.Cancel, Anchor = AnchorStyles.Right,
        };

        content.Controls.Add(picture, 0, 0);
        content.SetRowSpan(picture, 3);
        content.Controls.Add(title, 1, 0);
        content.Controls.Add(subtitle, 1, 1);
        content.Controls.Add(version, 1, 2);
        content.Controls.Add(credits, 1, 3);
        content.Controls.Add(source, 1, 4);
        content.Controls.Add(close, 1, 5);
        CancelButton = close;
        Controls.Add(content);
        ResumeLayout(false);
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

    protected override void Dispose(bool disposing)
    {
        base.Dispose(disposing);
        if (disposing)
        {
            logo.Dispose();
            heading.Dispose();
        }
    }
}
