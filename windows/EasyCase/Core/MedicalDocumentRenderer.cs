using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Drawing.Text;
using System.Text;

namespace EasyCase.Core;

/// <summary>
/// Renders the standard 入院记录 layout (A4) into a multi-page PDF or a long PNG image.
/// Uses GDI+ (System.Drawing.Common) for typesetting and a small built-in PDF 1.4 writer
/// that embeds each page as a high-resolution JPEG, so CJK text needs no PDF font embedding.
/// </summary>
public static class MedicalDocumentRenderer
{
    public const float PageWidth = 595.28f;   // A4 in PostScript points
    public const float PageHeight = 841.89f;
    private const float Left = 56f;
    private const float Right = 56f;
    private const float ContentWidth = PageWidth - Left - Right;
    private const float TopFirst = 54f;
    private const float TopNext = 58f;
    private const float Bottom = 786f;
    private const float BodySize = 12f;
    private const float FirstIndent = BodySize * 2f;
    private const float LineH = 18.6f;
    private const float InfoH = 17f;
    private const float InfoGap = 16f;
    private const float RightX = 300f;
    private const float RightWidth = PageWidth - Right - RightX;
    private const float VitalsRowH = 23f;
    private const int RenderDpi = 300;

    private sealed class TextOp
    {
        public float X, Y;
        public string Text = "";
        public Font Font = null!;
        public Brush Brush = null!;
    }

    private sealed class LineOp
    {
        public float X1, Y1, X2, Y2, Thickness;
        public Color Color;
    }

    private sealed class RectOp
    {
        public float L, T, R, B, Thickness;
        public Color Color;
    }

    private sealed class PageLayout
    {
        public List<TextOp> Texts { get; } = new();
        public List<LineOp> Lines { get; } = new();
        public List<RectOp> Rects { get; } = new();
        public int OpCount => Texts.Count + Lines.Count + Rects.Count;
    }

    private sealed class DocumentLayout : IDisposable
    {
        public readonly MedicalDocument Doc;
        public readonly List<PageLayout> Pages = new();
        public readonly Font TitleFont, SubtitleFont, InfoFont, SectionFont, BodyFont, BoldFont, SmallFont, CellLabelFont, CellValueFont, CellInlineLabelFont, CellInlineValueFont;
        public readonly SolidBrush TextBrush, MutedBrush;
        public readonly Color RuleColor, LightRuleColor;

        private readonly Bitmap _measureBitmap;
        private readonly Graphics _measure;
        private PageLayout _page = new();
        private float _y;

        public DocumentLayout(MedicalDocument doc)
        {
            Doc = doc;
            RuleColor = Color.FromArgb(30, 30, 30);
            LightRuleColor = Color.FromArgb(150, 150, 150);
            // 标准病历采用宋体正文；缺省时回退到系统中文衬线/黑体
            var family = PickFamily("SimSun", "NSimSun", "宋体", "Songti SC", "Noto Serif CJK SC", "STSong", "Microsoft YaHei UI", "Microsoft YaHei", "Segoe UI");
            TitleFont = new Font(family, 20f, FontStyle.Bold, GraphicsUnit.Point);
            SubtitleFont = new Font(family, 10.5f, FontStyle.Regular, GraphicsUnit.Point);
            InfoFont = new Font(family, 10.8f, FontStyle.Regular, GraphicsUnit.Point);
            SectionFont = new Font(family, 12.6f, FontStyle.Bold, GraphicsUnit.Point);
            BodyFont = new Font(family, BodySize, FontStyle.Regular, GraphicsUnit.Point);
            BoldFont = new Font(family, BodySize, FontStyle.Bold, GraphicsUnit.Point);
            SmallFont = new Font(family, 9f, FontStyle.Regular, GraphicsUnit.Point);
            CellLabelFont = new Font(family, 9.2f, FontStyle.Regular, GraphicsUnit.Point);
            CellValueFont = new Font(family, 10.8f, FontStyle.Bold, GraphicsUnit.Point);
            CellInlineLabelFont = new Font(family, 9.2f, FontStyle.Bold, GraphicsUnit.Point);
            CellInlineValueFont = new Font(family, 9.2f, FontStyle.Regular, GraphicsUnit.Point);
            TextBrush = new SolidBrush(Color.FromArgb(17, 17, 17));
            MutedBrush = new SolidBrush(Color.FromArgb(70, 70, 70));

            _measureBitmap = new Bitmap(8, 8);
            _measureBitmap.SetResolution(96, 96);
            _measure = Graphics.FromImage(_measureBitmap);
            _measure.PageUnit = GraphicsUnit.Point;
            _measure.TextRenderingHint = TextRenderingHint.AntiAlias;
            Build();
        }

        private static FontFamily PickFamily(params string[] names)
        {
            var installed = FontFamily.Families.Select(f => f.Name).ToHashSet(StringComparer.OrdinalIgnoreCase);
            foreach (var name in names)
            {
                if (installed.Contains(name))
                {
                    try { return new FontFamily(name); } catch { }
                }
            }
            return FontFamily.GenericSansSerif;
        }

        private float Measure(string text, Font font) =>
            string.IsNullOrEmpty(text) ? 0f : _measure.MeasureString(text, font, new SizeF(100000, 1000), StringFormat.GenericTypographic).Width;

        private static List<string> Tokenize(string text)
        {
            var tokens = new List<string>();
            var i = 0;
            while (i < text.Length)
            {
                var c = text[i];
                if (c == '\n') { tokens.Add("\n"); i++; continue; }
                if (c == ' ' || c == '\t') { tokens.Add(" "); i++; continue; }
                if (c < 128)
                {
                    var j = i;
                    while (j < text.Length && text[j] < 128 && text[j] != ' ' && text[j] != '\t' && text[j] != '\n') j++;
                    tokens.Add(text.Substring(i, j - i));
                    i = j;
                }
                else
                {
                    if (char.IsHighSurrogate(c) && i + 1 < text.Length && char.IsLowSurrogate(text[i + 1]))
                    {
                        tokens.Add(text.Substring(i, 2));
                        i += 2;
                    }
                    else
                    {
                        tokens.Add(c.ToString());
                        i++;
                    }
                }
            }
            return tokens;
        }

        private List<string> Wrap(string? text, Font font, float firstWidth, float restWidth)
        {
            var result = new List<string>();
            var paragraphs = (text ?? "").Replace("\r\n", "\n").Replace('\r', '\n').Split('\n');
            foreach (var paragraph in paragraphs)
            {
                var cur = new StringBuilder();
                float curW = 0;
                var firstLine = true;
                float Limit() => firstLine ? firstWidth : restWidth;
                void Flush()
                {
                    result.Add(cur.ToString().TrimEnd());
                    cur.Clear();
                    curW = 0;
                    firstLine = false;
                }
                static bool IsClosingPunct(string tok) => tok.Length == 1 && "，。、；：？！）】》」』”’".Contains(tok[0]);
                foreach (var tok in Tokenize(paragraph))
                {
                    if (tok == "\n") { Flush(); continue; }
                    var tw = Measure(tok, font);
                    if (tok == " ")
                    {
                        if (cur.Length == 0) continue;
                        if (curW + tw > Limit()) { Flush(); continue; }
                        cur.Append(' ');
                        curW += tw;
                        continue;
                    }
                    // 行首避头点：句读等收尾标点不另起一行
                    if (curW + tw > Limit() && cur.Length > 0 && !IsClosingPunct(tok)) Flush();
                    var lim = Limit();
                    if (tw > lim)
                    {
                        foreach (var ch in tok)
                        {
                            var cw = Measure(ch.ToString(), font);
                            if (curW + cw > Limit() && cur.Length > 0) Flush();
                            cur.Append(ch);
                            curW += cw;
                        }
                    }
                    else
                    {
                        cur.Append(tok);
                        curW += tw;
                    }
                }
                result.Add(cur.ToString().TrimEnd());
            }
            if (result.Count == 0) result.Add("");
            return result;
        }

        private void NewPage()
        {
            Pages.Add(_page);
            _page = new PageLayout();
            _y = TopNext;
        }

        private void Ensure(float height)
        {
            if (_y + height > Bottom && _page.OpCount > 0) NewPage();
        }

        private void AddText(float x, float y, string text, Font font, Brush brush)
        {
            if (text.Length == 0) return;
            _page.Texts.Add(new TextOp { X = x, Y = y, Text = text, Font = font, Brush = brush });
        }

        private void AddLine(float x1, float y1, float x2, float y2, float thickness, Color color)
        {
            _page.Lines.Add(new LineOp { X1 = x1, Y1 = y1, X2 = x2, Y2 = y2, Thickness = thickness, Color = color });
        }

        private void AddRect(float left, float top, float right, float bottom, float thickness, Color color)
        {
            _page.Rects.Add(new RectOp { L = left, T = top, R = right, B = bottom, Thickness = thickness, Color = color });
        }

        /// <summary>通用段落渲染：首行可带加粗前缀，支持首行缩进、多行分段、行首避头点与分页。</summary>
        private void RenderParagraph(string prefix, string text, float baseX, float width, float indent, float gapAfter = 2.5f)
        {
            var sourceParas = (text ?? "").Replace("\r\n", "\n").Replace('\r', '\n').Split('\n');
            for (var pi = 0; pi < sourceParas.Length; pi++)
            {
                var sourcePrefix = pi == 0 ? prefix : "";
                var prefixW = sourcePrefix.Length > 0 ? Measure(sourcePrefix, BoldFont) : 0f;
                var firstWidth = Math.Max(60f, width - indent - prefixW);
                var lines = Wrap(sourceParas[pi], BodyFont, firstWidth, width);
                if (sourcePrefix.Length == 0 && lines.Count == 1 && lines[0].Length == 0)
                {
                    if (sourceParas.Length > 1 && pi != sourceParas.Length - 1)
                    {
                        if (_y + LineH > Bottom) NewPage();
                        _y += LineH;
                    }
                    continue;
                }
                if (_y + LineH > Bottom) NewPage();
                for (var li = 0; li < lines.Count; li++)
                {
                    if (_y + LineH > Bottom) NewPage();
                    if (li == 0)
                    {
                        if (sourcePrefix.Length > 0) AddText(baseX + indent, _y, sourcePrefix, BoldFont, TextBrush);
                        AddText(baseX + indent + prefixW, _y, lines[li], BodyFont, TextBrush);
                    }
                    else
                    {
                        var restX = baseX == Left && indent > 0f ? Left : baseX;
                        AddText(restX, _y, lines[li], BodyFont, TextBrush);
                    }
                    _y += LineH;
                }
            }
            _y += gapAfter;
        }

        private void RenderInfoGrid(List<(string Left, string Right)> rows)
        {
            var available = ContentWidth - InfoGap;
            var leftW = available * 0.46f;
            var rightW = available - leftW;
            var rightX = Left + leftW + InfoGap;
            foreach (var (leftText, rightText) in rows)
            {
                var leftLines = Wrap(leftText, InfoFont, leftW, leftW);
                var rightLines = Wrap(rightText, InfoFont, rightW, rightW);
                var rowLines = Math.Max(leftLines.Count, rightLines.Count);
                var rowH = rowLines * InfoH;
                if (_y + rowH > Bottom) NewPage();
                for (var i = 0; i < rowLines; i++)
                {
                    var ly = _y + i * InfoH;
                    if (i < leftLines.Count) AddText(Left, ly, leftLines[i], InfoFont, TextBrush);
                    if (i < rightLines.Count) AddText(rightX, ly, rightLines[i], InfoFont, TextBrush);
                }
                _y += rowH;
            }
            // 基本信息两栏之间与下方不加分割线（保持简洁无框样式）
            _y += 10f;
        }

        private void RenderVitals(List<List<(string Label, string Value)>> rows)
        {
            var colW = ContentWidth / MedicalDocumentBuilder.VitalsColumns;
            if (_y + 4f + rows.Count * VitalsRowH > Bottom) NewPage();
            else _y += 4f;
            foreach (var row in rows)
            {
                if (_y + VitalsRowH > Bottom) NewPage();
                var top = _y;
                var x = Left;
                for (var i = 0; i < MedicalDocumentBuilder.VitalsColumns; i++)
                {
                    var cell = i < row.Count ? row[i] : ("", "");
                    // 无框 4 栏：每格按「加粗标签：数值」行内排版（如 体温（T）：36.5℃）
                    if (cell.Item1.Length > 0)
                    {
                        var label = cell.Item1 + "：";
                        AddText(x + 2f, top + 3.5f, label, CellInlineLabelFont, TextBrush);
                        AddText(x + 2f + Measure(label, CellInlineLabelFont), top + 3.5f, cell.Item2, CellInlineValueFont, TextBrush);
                    }
                    x += colW;
                }
                _y += VitalsRowH;
            }
            _y += 6f;
        }

        private void Build()
        {
            _y = TopFirst;
            var blocks = Doc.Blocks;
            for (var i = 0; i < blocks.Count; i++)
            {
                var block = blocks[i];
                switch (block)
                {
                    case DocTitle title:
                        {
                            var tw = Measure(title.Title, TitleFont);
                            AddText((PageWidth - tw) / 2f, _y, title.Title, TitleFont, TextBrush);
                            _y += 30f;
                            if (title.Subtitle.Length > 0)
                            {
                                var sw = Measure(title.Subtitle, SubtitleFont);
                                AddText((PageWidth - sw) / 2f, _y, title.Subtitle, SubtitleFont, MutedBrush);
                                _y += 16f;
                            }
                            AddLine(Left, _y + 1f, PageWidth - Right, _y + 1f, 1.1f, RuleColor);
                            AddLine(Left, _y + 4.2f, PageWidth - Right, _y + 4.2f, 0.4f, RuleColor);
                            _y += 14f;
                            break;
                        }
                    case DocInfoGrid grid:
                        RenderInfoGrid(grid.Rows);
                        break;
                    case DocSection section:
                        {
                            // 居中章节标题（体格检查 / 专科情况 / 辅助检查）
                            if (_y + 48f > Bottom) NewPage();
                            else _y += 8f;
                            var tw = Measure(section.Title, SectionFont);
                            AddText((PageWidth - tw) / 2f, _y, section.Title, SectionFont, TextBrush);
                            _y += 24f;
                            break;
                        }
                    case DocInline inline:
                        RenderParagraph(inline.Title + "：", inline.Text, Left, ContentWidth, 0f);
                        break;
                    case DocPara para:
                        RenderParagraph(para.Prefix, para.Text, Left, ContentWidth, FirstIndent);
                        break;
                    case DocRight right:
                        RenderParagraph(right.Prefix + "：", right.Text, RightX, RightWidth, 0f);
                        break;
                    case DocVitals vitals:
                        RenderVitals(vitals.Rows);
                        break;
                    case DocSpacer spacer:
                        if (_y + spacer.Height + 46f > Bottom) NewPage();
                        else _y += spacer.Height;
                        break;
                    case DocSign sign:
                        {
                            // 医师签名与日期：整体位于页面右侧，块内左对齐，且两行不拆页
                            if (i == 0 || blocks[i - 1] is not DocSign) Ensure(46f);
                            else Ensure(20f);
                            AddText(RightX, _y, sign.Text, BodyFont, TextBrush);
                            _y += 20f;
                            break;
                        }
                }
            }
            Pages.Add(_page);
            if (Pages.Count == 0) Pages.Add(new PageLayout());
        }

        public void Draw(Graphics g, PageLayout page, int pageIndex, int totalPages)
        {
            foreach (var rule in page.Rects)
            {
                using var pen = new Pen(rule.Color, rule.Thickness);
                g.DrawRectangle(pen, rule.L, rule.T, rule.R - rule.L, rule.B - rule.T);
            }
            foreach (var line in page.Lines)
            {
                using var pen = new Pen(line.Color, line.Thickness);
                g.DrawLine(pen, line.X1, line.Y1, line.X2, line.Y2);
            }
            foreach (var op in page.Texts)
                g.DrawString(op.Text, op.Font, op.Brush, new PointF(op.X, op.Y), StringFormat.GenericTypographic);

            // Running header on continuation pages
            if (pageIndex > 0)
            {
                g.DrawString("入 院 记 录", SmallFont, MutedBrush, new PointF(Left, 28f), StringFormat.GenericTypographic);
                var right = $"姓名：{Doc.PatientName}";
                var rw = Measure(right, SmallFont);
                g.DrawString(right, SmallFont, MutedBrush, new PointF(PageWidth - Right - rw, 28f), StringFormat.GenericTypographic);
                using var pen = new Pen(Color.FromArgb(70, 70, 70), 0.5f);
                g.DrawLine(pen, Left, 42f, PageWidth - Right, 42f);
            }

            // Footer: centered page number only
            var pageText = $"第 {pageIndex + 1} 页 / 共 {totalPages} 页";
            var pw = Measure(pageText, SmallFont);
            g.DrawString(pageText, SmallFont, MutedBrush, new PointF((PageWidth - pw) / 2f, PageHeight - 46f), StringFormat.GenericTypographic);
        }

        public void Dispose()
        {
            _measure.Dispose();
            _measureBitmap.Dispose();
            foreach (var f in new[] { TitleFont, SubtitleFont, InfoFont, SectionFont, BodyFont, BoldFont, SmallFont, CellLabelFont, CellValueFont }) f.Dispose();
            TextBrush.Dispose();
            MutedBrush.Dispose();
        }
    }

    // ------------------------------------------------------------------ public API

    public static int CountPages(MedicalDocument doc)
    {
        using var layout = new DocumentLayout(doc);
        return layout.Pages.Count;
    }

    /// <summary>Renders a multi-page A4 PDF (each page is a 300-dpi JPEG embedded at 595.28 × 841.89 pt).</summary>
    public static byte[] RenderPdf(MedicalDocument doc)
    {
        using var layout = new DocumentLayout(doc);
        var pagesJpeg = new List<byte[]>();
        var wPx = 0;
        var hPx = 0;
        for (var i = 0; i < layout.Pages.Count; i++)
        {
            using var bmp = RenderPageBitmap(layout, i);
            wPx = bmp.Width;
            hPx = bmp.Height;
            pagesJpeg.Add(EncodeJpeg(bmp, 95L));
        }
        return PdfWriter.Write(pagesJpeg, wPx, hPx, PageWidth, PageHeight);
    }

    /// <summary>Renders every page at 300 dpi and stacks them vertically into one PNG long image.</summary>
    public static byte[] RenderPng(MedicalDocument doc)
    {
        using var layout = new DocumentLayout(doc);
        const int gap = 36;
        var w = (int)Math.Round(PageWidth / 72.0 * RenderDpi);
        var h = (int)Math.Round(PageHeight / 72.0 * RenderDpi);
        var totalH = layout.Pages.Count * h + (layout.Pages.Count - 1) * gap;
        using var canvas = new Bitmap(w, totalH, PixelFormat.Format24bppRgb);
        canvas.SetResolution(RenderDpi, RenderDpi);
        using (var g = Graphics.FromImage(canvas))
        {
            g.Clear(Color.FromArgb(229, 231, 235));
            for (var i = 0; i < layout.Pages.Count; i++)
            {
                // Render one page at a time to keep peak memory low for multi-page long images.
                using var bmp = RenderPageBitmap(layout, i);
                g.DrawImageUnscaled(bmp, 0, i * (h + gap));
            }
        }
        using var ms = new MemoryStream();
        canvas.Save(ms, ImageFormat.Png);
        return ms.ToArray();
    }

    private static Bitmap RenderPageBitmap(DocumentLayout layout, int pageIndex)
    {
        var wPx = (int)Math.Round(PageWidth / 72.0 * RenderDpi);
        var hPx = (int)Math.Round(PageHeight / 72.0 * RenderDpi);
        var bmp = new Bitmap(wPx, hPx, PixelFormat.Format24bppRgb);
        bmp.SetResolution(RenderDpi, RenderDpi);
        using var g = Graphics.FromImage(bmp);
        g.Clear(Color.White);
        g.PageUnit = GraphicsUnit.Point;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
        g.InterpolationMode = InterpolationMode.HighQualityBicubic;
        layout.Draw(g, layout.Pages[pageIndex], pageIndex, layout.Pages.Count);
        return bmp;
    }

    private static byte[] EncodeJpeg(Bitmap bmp, long quality)
    {
        var codec = ImageCodecInfo.GetImageEncoders().First(c => c.FormatID == ImageFormat.Jpeg.Guid);
        using var parameters = new EncoderParameters(1);
        parameters.Param[0] = new EncoderParameter(System.Drawing.Imaging.Encoder.Quality, quality);
        using var ms = new MemoryStream();
        bmp.Save(ms, codec, parameters);
        return ms.ToArray();
    }
}

/// <summary>Minimal PDF 1.4 writer for full-page JPEG images (one image per A4 page).</summary>
internal static class PdfWriter
{
    public static byte[] Write(IReadOnlyList<byte[]> pageJpegs, int imageW, int imageH, float pageW, float pageH)
    {
        var ms = new MemoryStream();
        var offsets = new Dictionary<int, long>();
        var nextObj = 3;
        var pageObjNums = new List<int>();
        var imageObjNums = new List<int>();
        var contentObjNums = new List<int>();
        for (var i = 0; i < pageJpegs.Count; i++)
        {
            pageObjNums.Add(nextObj++);
            imageObjNums.Add(nextObj++);
            contentObjNums.Add(nextObj++);
        }
        var totalObjects = nextObj; // objects 1 .. nextObj-1

        void Ascii(string s)
        {
            var bytes = Encoding.ASCII.GetBytes(s);
            ms.Write(bytes, 0, bytes.Length);
        }

        void BeginObj(int num)
        {
            offsets[num] = ms.Position;
            Ascii($"{num} 0 obj\n");
        }

        Ascii("%PDF-1.4\n%âãÏÓ\n");
        // 1: catalog
        BeginObj(1);
        Ascii("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        // 2: pages
        BeginObj(2);
        Ascii($"<< /Type /Pages /Kids [{string.Join(" ", pageObjNums.Select(n => $"{n} 0 R"))}] /Count {pageJpegs.Count} >>\nendobj\n");

        var pw = pageW.ToString("0.##", System.Globalization.CultureInfo.InvariantCulture);
        var ph = pageH.ToString("0.##", System.Globalization.CultureInfo.InvariantCulture);
        for (var i = 0; i < pageJpegs.Count; i++)
        {
            var pageNum = pageObjNums[i];
            var imgNum = imageObjNums[i];
            var contentNum = contentObjNums[i];
            BeginObj(pageNum);
            Ascii($"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 {pw} {ph}] /Resources << /XObject << /Im0 {imgNum} 0 R >> /ProcSet [/PDF /ImageC] >> /Contents {contentNum} 0 R >>\nendobj\n");

            var content = $"q {pw} 0 0 {ph} 0 0 cm\n/Im0 Do\nQ\n";
            var contentBytes = Encoding.ASCII.GetBytes(content);
            BeginObj(contentNum);
            Ascii($"<< /Length {contentBytes.Length} >>\nstream\n");
            ms.Write(contentBytes, 0, contentBytes.Length);
            Ascii("endstream\nendobj\n");

            var jpeg = pageJpegs[i];
            BeginObj(imgNum);
            Ascii($"<< /Type /XObject /Subtype /Image /Width {imageW} /Height {imageH} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length {jpeg.Length} >>\nstream\n");
            ms.Write(jpeg, 0, jpeg.Length);
            Ascii("\nendstream\nendobj\n");
        }

        var xrefPos = ms.Position;
        Ascii($"xref\n0 {totalObjects}\n");
        Ascii("0000000000 65535 f \n");
        for (var n = 1; n < totalObjects; n++)
            Ascii($"{offsets.GetValueOrDefault(n):D10} 00000 n \n");
        Ascii($"trailer\n<< /Size {totalObjects} /Root 1 0 R >>\nstartxref\n{xrefPos}\n%%EOF\n");
        return ms.ToArray();
    }
}
