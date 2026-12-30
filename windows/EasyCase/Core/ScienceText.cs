using System.Text;
using System.Text.RegularExpressions;

namespace EasyCase.Core;

/// <summary>Converts 10^9 / SpO_2 style markers to Unicode superscript/subscript for lab data entry.</summary>
public static class ScienceText
{
    private static readonly Dictionary<char, char> Superscript = new()
    {
        ['0'] = '⁰', ['1'] = '¹', ['2'] = '²', ['3'] = '³', ['4'] = '⁴',
        ['5'] = '⁵', ['6'] = '⁶', ['7'] = '⁷', ['8'] = '⁸', ['9'] = '⁹',
        ['+'] = '⁺', ['-'] = '⁻', ['='] = '⁼', ['('] = '⁽', [')'] = '⁾',
        ['n'] = 'ⁿ', ['i'] = 'ⁱ',
    };

    private static readonly Dictionary<char, char> Subscript = new()
    {
        ['0'] = '₀', ['1'] = '₁', ['2'] = '₂', ['3'] = '₃', ['4'] = '₄',
        ['5'] = '₅', ['6'] = '₆', ['7'] = '₇', ['8'] = '₈', ['9'] = '₉',
        ['+'] = '₊', ['-'] = '₋', ['='] = '₌', ['('] = '₍', [')'] = '₎',
        ['a'] = 'ₐ', ['e'] = 'ₑ', ['o'] = 'ₒ', ['x'] = 'ₓ', ['h'] = 'ₕ',
        ['k'] = 'ₖ', ['l'] = 'ₗ', ['m'] = 'ₘ', ['n'] = 'ₙ', ['p'] = 'ₚ',
        ['s'] = 'ₛ', ['t'] = 'ₜ',
    };

    public static string ToSuperscript(string? text) => Convert(text, Superscript);
    public static string ToSubscript(string? text) => Convert(text, Subscript);

    private static string Convert(string? text, Dictionary<char, char> map)
    {
        if (string.IsNullOrEmpty(text)) return text ?? "";
        var sb = new StringBuilder(text.Length);
        foreach (var ch in text)
            if (!map.TryGetValue(ch, out var mapped)) return text;
            else sb.Append(mapped);
        return sb.ToString();
    }

    public static string NormalizeScientific(string? raw)
    {
        var text = raw ?? "";
        text = Regex.Replace(text, @"\^\{([^{}]+)\}", m => AllMapped(m.Groups[1].Value, Superscript) ? Convert(m.Groups[1].Value, Superscript) : m.Value);
        text = Regex.Replace(text, @"\^([+-]?[0-9]+)", m => AllMapped(m.Groups[1].Value, Superscript) ? Convert(m.Groups[1].Value, Superscript) : m.Value);
        text = Regex.Replace(text, @"_\{([^{}]+)\}", m => AllMapped(m.Groups[1].Value, Subscript) ? Convert(m.Groups[1].Value, Subscript) : m.Value);
        text = Regex.Replace(text, @"_([0-9]+)", m => AllMapped(m.Groups[1].Value, Subscript) ? Convert(m.Groups[1].Value, Subscript) : m.Value);
        return text;
    }

    private static bool AllMapped(string text, Dictionary<char, char> map)
    {
        if (text.Length == 0) return false;
        foreach (var ch in text) if (!map.ContainsKey(ch)) return false;
        return true;
    }
}
