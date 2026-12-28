using EasyCase.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using System.Runtime.InteropServices.WindowsRuntime;
using Windows.Storage.Streams;

namespace EasyCase.Pages;

public sealed partial class EditorPage
{
    /// <summary>
    /// 点击分享/导出：先生成标准病历图片并预览，再选择保存 PNG/PDF 或打开更多导出与复制。
    /// </summary>
    private async Task ShowPreviewDialogAsync()
    {
        if (_record is null || _template is null) return;
        AppLog.Action("preview_open", $"record={LogRedactor.ShortId(_record.Id)} template={_template.Id}");
        byte[] png;
        try
        {
            var doc = MedicalDocument.Build(_record, _template, Store.Catalog);
            png = await Task.Run(() => MedicalDocumentRenderer.RenderPng(doc));
            AppLog.Info("Preview", $"render success bytes={png.Length} dpi=300");
        }
        catch (Exception e)
        {
            AppLog.Error("Preview", "render failed", e);
            ShowToast("生成标准病历预览失败：" + e.Message, InfoBarSeverity.Error);
            return;
        }

        ContentDialog? previewDialog = null;
        var moreClicked = false;
        var stack = new StackPanel { Spacing = 10, MinWidth = 620, MaxWidth = 880 };
        stack.Children.Add(Ui.Caption($"{(string.IsNullOrWhiteSpace(_record.Patient.Name) ? "未命名患者" : _record.Patient.Name.Trim())} · {_template.Name} · 分享前预览（保存为 300 DPI 高清图片）"));

        var image = new Image
        {
            Stretch = Stretch.Uniform,
            HorizontalAlignment = HorizontalAlignment.Center,
            MaxWidth = 820,
        };
        try
        {
            using var ras = new InMemoryRandomAccessStream();
            await ras.WriteAsync(png.AsBuffer());
            ras.Seek(0);
            var bmp = new BitmapImage();
            await bmp.SetSourceAsync(ras);
            image.Source = bmp;
        }
        catch
        {
            image.Source = null;
        }

        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        var moreBtn = Ui.SecondaryButton("更多导出 / 复制 / JSON", null, Ico.Export);
        moreBtn.Click += (_, _) =>
        {
            AppLog.Action("preview_more_export");
            moreClicked = true;
            previewDialog?.Hide();
        };
        actions.Children.Add(moreBtn);
        stack.Children.Add(actions);

        var scroll = new ScrollViewer
        {
            Content = image,
            MaxHeight = 600,
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
            Background = Ui.Brush("M3SurfaceVariantBrush"),
            CornerRadius = new CornerRadius(12),
            Padding = new Thickness(8),
        };
        stack.Children.Add(scroll);
        stack.Children.Add(Ui.Caption("点击下方「保存 300 DPI 图片」可另存 PNG 长图，点击「保存 PDF」可另存 A4 多页 PDF；两者均按 300 DPI 输出。"));

        previewDialog = new ContentDialog
        {
            XamlRoot = RootGrid.XamlRoot,
            Title = "标准病历图片预览",
            Content = stack,
            PrimaryButtonText = "保存 300 DPI 图片",
            SecondaryButtonText = "保存 PDF",
            CloseButtonText = "关闭",
            DefaultButton = ContentDialogButton.Primary,
        };
        try { previewDialog.Resources["ContentDialogMaxWidth"] = 940d; } catch { }
        var result = await previewDialog.ShowAsync();
        if (result == ContentDialogResult.Primary)
        {
            AppLog.Action("preview_save_png");
            await ExportStandardDocumentAsync(pdf: false);
        }
        else if (result == ContentDialogResult.Secondary)
        {
            AppLog.Action("preview_save_pdf");
            await ExportStandardDocumentAsync(pdf: true);
        }
        if (result == ContentDialogResult.None && moreClicked)
        {
            await ShowExportDialogAsync();
        }
    }
}
