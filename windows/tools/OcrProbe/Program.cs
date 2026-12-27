using Windows.Globalization;
using Windows.Graphics.Imaging;
using Windows.Media.Ocr;
using Windows.Storage;

// Small diagnostic console: verifies Windows.Media.Ocr recognizes Chinese text on this machine.
Console.OutputEncoding = System.Text.Encoding.UTF8;
var path = args.Length > 0 ? args[0] : throw new ArgumentException("usage: OcrProbe <image>");
var langs = OcrEngine.AvailableRecognizerLanguages.Select(l => l.LanguageTag + " (" + l.DisplayName + ")").ToList();
Console.WriteLine("OCR languages: " + string.Join(", ", langs));
var engine = OcrEngine.TryCreateFromLanguage(new Language("zh-Hans-CN")) ?? OcrEngine.TryCreateFromUserProfileLanguages();
if (engine is null)
{
    Console.WriteLine("NO_ENGINE");
    return 2;
}
var file = await StorageFile.GetFileFromPathAsync(Path.GetFullPath(path));
using var stream = await file.OpenAsync(FileAccessMode.Read);
var decoder = await BitmapDecoder.CreateAsync(stream);
var scale = Math.Min(1.0, 3000.0 / Math.Max(1, decoder.PixelWidth));
var transform = new BitmapTransform
{
    ScaledWidth = (uint)Math.Max(1, Math.Round(decoder.PixelWidth * scale)),
    ScaledHeight = (uint)Math.Max(1, Math.Round(decoder.PixelHeight * scale)),
    InterpolationMode = BitmapInterpolationMode.Fant,
};
using var bitmap = await decoder.GetSoftwareBitmapAsync(BitmapPixelFormat.Bgra8, BitmapAlphaMode.Premultiplied, transform,
    ExifOrientationMode.RespectExifOrientation, ColorManagementMode.DoNotColorManage);
var result = await engine.RecognizeAsync(bitmap);
Console.WriteLine("--- recognized ---");
Console.WriteLine(string.Join("\n", result.Lines.Select(l => l.Text.Trim()).Where(t => t.Length > 0)));
return 0;
