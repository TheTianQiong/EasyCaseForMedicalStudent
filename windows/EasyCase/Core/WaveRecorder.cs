using System.Runtime.InteropServices;

namespace EasyCase.Core;

/// <summary>
/// Minimal microphone recorder using winmm waveIn (16 kHz, mono, 16-bit PCM → WAV).
/// Used for online speech-to-text; no external packages required.
/// </summary>
public sealed class WaveRecorder
{
    private const int SampleRate = 16000;
    private const int Channels = 1;
    private const int BitsPerSample = 16;
    private const int BufferMs = 200;
    private const int BufferCount = 4;
    private const uint WaveMapper = 0xFFFFFFFF;
    private const uint CallbackNull = 0;
    private const uint WhdrDone = 0x00000001;

    [StructLayout(LayoutKind.Sequential, Pack = 1)]
    private struct WaveFormatEx
    {
        public ushort wFormatTag;
        public ushort nChannels;
        public uint nSamplesPerSec;
        public uint nAvgBytesPerSec;
        public ushort nBlockAlign;
        public ushort wBitsPerSample;
        public ushort cbSize;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct WaveHdr
    {
        public IntPtr lpData;
        public uint dwBufferLength;
        public uint dwBytesRecorded;
        public IntPtr dwUser;
        public uint dwFlags;
        public uint dwLoops;
        public IntPtr lpNext;
        public IntPtr reserved;
    }

    [DllImport("winmm.dll")] private static extern int waveInOpen(out IntPtr hwi, uint uDeviceID, ref WaveFormatEx pwfx, IntPtr dwCallback, IntPtr dwInstance, uint fdwOpen);
    [DllImport("winmm.dll")] private static extern int waveInPrepareHeader(IntPtr hwi, IntPtr pwh, uint cbwh);
    [DllImport("winmm.dll")] private static extern int waveInUnprepareHeader(IntPtr hwi, IntPtr pwh, uint cbwh);
    [DllImport("winmm.dll")] private static extern int waveInAddBuffer(IntPtr hwi, IntPtr pwh, uint cbwh);
    [DllImport("winmm.dll")] private static extern int waveInStart(IntPtr hwi);
    [DllImport("winmm.dll")] private static extern int waveInStop(IntPtr hwi);
    [DllImport("winmm.dll")] private static extern int waveInReset(IntPtr hwi);
    [DllImport("winmm.dll")] private static extern int waveInClose(IntPtr hwi);

    private IntPtr _hwi = IntPtr.Zero;
    private IntPtr[] _headers = Array.Empty<IntPtr>();
    private IntPtr[] _buffers = Array.Empty<IntPtr>();
    private int _bufferSize;
    private readonly MemoryStream _pcm = new();
    private readonly object _gate = new();
    private volatile bool _recording;
    private Task? _pump;
    private string _outputPath = "";

    public bool IsRecording => _recording;

    /// <summary>Starts recording to memory; call <see cref="StopAsync"/> to get the WAV path.</summary>
    public void Start(string outputPath)
    {
        if (_recording) throw new InvalidOperationException("已在录音中");
        _outputPath = outputPath;
        _pcm.SetLength(0);
        var format = new WaveFormatEx
        {
            wFormatTag = 1, // PCM
            nChannels = Channels,
            nSamplesPerSec = SampleRate,
            nAvgBytesPerSec = SampleRate * Channels * BitsPerSample / 8,
            nBlockAlign = Channels * BitsPerSample / 8,
            wBitsPerSample = BitsPerSample,
            cbSize = 0,
        };
        var rc = waveInOpen(out _hwi, WaveMapper, ref format, IntPtr.Zero, IntPtr.Zero, CallbackNull);
        if (rc != 0) throw new InvalidOperationException($"无法打开麦克风（错误码 {rc}），请检查麦克风是否已连接并在系统隐私设置中允许应用使用麦克风");
        _bufferSize = SampleRate * Channels * BitsPerSample / 8 * BufferMs / 1000;
        _headers = new IntPtr[BufferCount];
        _buffers = new IntPtr[BufferCount];
        var sizeOfHeader = Marshal.SizeOf<WaveHdr>();
        for (var i = 0; i < BufferCount; i++)
        {
            _buffers[i] = Marshal.AllocHGlobal(_bufferSize);
            _headers[i] = Marshal.AllocHGlobal(sizeOfHeader);
            var hdr = new WaveHdr { lpData = _buffers[i], dwBufferLength = (uint)_bufferSize };
            Marshal.StructureToPtr(hdr, _headers[i], false);
            var prc = waveInPrepareHeader(_hwi, _headers[i], (uint)sizeOfHeader);
            if (prc != 0) { Cleanup(); throw new InvalidOperationException($"初始化录音缓冲区失败（错误码 {prc}）"); }
            waveInAddBuffer(_hwi, _headers[i], (uint)sizeOfHeader);
        }
        rc = waveInStart(_hwi);
        if (rc != 0) { Cleanup(); throw new InvalidOperationException($"无法开始录音（错误码 {rc}）"); }
        _recording = true;
        _pump = Task.Run(PumpAsync);
    }

    private async Task PumpAsync()
    {
        while (_recording)
        {
            Drain(reAdd: true);
            await Task.Delay(25);
        }
    }

    private void Drain(bool reAdd)
    {
        lock (_gate)
        {
            var sizeOfHeader = Marshal.SizeOf<WaveHdr>();
            for (var i = 0; i < _headers.Length; i++)
            {
                if (_headers[i] == IntPtr.Zero) continue;
                var hdr = Marshal.PtrToStructure<WaveHdr>(_headers[i]);
                if ((hdr.dwFlags & WhdrDone) == 0) continue;
                if (hdr.dwBytesRecorded > 0)
                {
                    var chunk = new byte[hdr.dwBytesRecorded];
                    Marshal.Copy(hdr.lpData, chunk, 0, chunk.Length);
                    _pcm.Write(chunk, 0, chunk.Length);
                }
                if (reAdd && _recording)
                {
                    hdr.dwBytesRecorded = 0;
                    hdr.dwFlags = 0;
                    Marshal.StructureToPtr(hdr, _headers[i], false);
                    waveInAddBuffer(_hwi, _headers[i], (uint)sizeOfHeader);
                }
            }
        }
    }

    /// <summary>Stops recording and writes the WAV file. Returns null when no audio was captured.</summary>
    public async Task<string?> StopAsync()
    {
        if (!_recording) return null;
        _recording = false;
        if (_pump is not null)
        {
            try { await _pump.WaitAsync(TimeSpan.FromSeconds(2)); } catch { }
        }
        try
        {
            if (_hwi != IntPtr.Zero)
            {
                waveInStop(_hwi);
                waveInReset(_hwi);
            }
            await Task.Delay(60);
            Drain(reAdd: false);
        }
        catch { }
        Cleanup();
        var pcm = _pcm.ToArray();
        if (pcm.Length < 320) return null; // < ~10 ms of audio
        try
        {
            var dir = Path.GetDirectoryName(_outputPath);
            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
            using (var fs = new FileStream(_outputPath, FileMode.Create, FileAccess.Write))
            using (var bw = new BinaryWriter(fs))
            {
                var dataLen = pcm.Length;
                bw.Write(System.Text.Encoding.ASCII.GetBytes("RIFF"));
                bw.Write(36 + dataLen);
                bw.Write(System.Text.Encoding.ASCII.GetBytes("WAVE"));
                bw.Write(System.Text.Encoding.ASCII.GetBytes("fmt "));
                bw.Write(16);
                bw.Write((short)1);
                bw.Write((short)Channels);
                bw.Write(SampleRate);
                bw.Write(SampleRate * Channels * BitsPerSample / 8);
                bw.Write((short)(Channels * BitsPerSample / 8));
                bw.Write((short)BitsPerSample);
                bw.Write(System.Text.Encoding.ASCII.GetBytes("data"));
                bw.Write(dataLen);
                bw.Write(pcm);
            }
            return _outputPath;
        }
        catch
        {
            return null;
        }
    }

    public void Cancel()
    {
        if (!_recording) return;
        _recording = false;
        try { _pump?.Wait(TimeSpan.FromMilliseconds(500)); } catch { }
        Cleanup();
    }

    private void Cleanup()
    {
        lock (_gate)
        {
            var sizeOfHeader = Marshal.SizeOf<WaveHdr>();
            for (var i = 0; i < _headers.Length; i++)
            {
                if (_headers[i] == IntPtr.Zero) continue;
                try { if (_hwi != IntPtr.Zero) waveInUnprepareHeader(_hwi, _headers[i], (uint)sizeOfHeader); } catch { }
                Marshal.FreeHGlobal(_headers[i]);
                _headers[i] = IntPtr.Zero;
                if (_buffers[i] != IntPtr.Zero)
                {
                    Marshal.FreeHGlobal(_buffers[i]);
                    _buffers[i] = IntPtr.Zero;
                }
            }
            if (_hwi != IntPtr.Zero)
            {
                try { waveInClose(_hwi); } catch { }
                _hwi = IntPtr.Zero;
            }
            _headers = Array.Empty<IntPtr>();
            _buffers = Array.Empty<IntPtr>();
        }
    }
}
