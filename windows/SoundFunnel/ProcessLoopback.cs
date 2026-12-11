using System.Runtime.InteropServices;
using NAudio.CoreAudioApi;
using NAudio.CoreAudioApi.Interfaces;
using NAudio.Wave;

namespace SoundFunnel;

// Captures application render streams before endpoint volume/mute (Windows build 20348+).
sealed class ProcessLoopback : IDisposable
{
    readonly ManualResetEvent stop = new(false);
    readonly TaskCompletionSource ready = new(TaskCreationOptions.RunContinuationsAsynchronously);
    readonly Thread worker;
    const int SilenceGapMs = 30, SilenceHoldMs = 3000;
    public event Action<byte[]>? Data;
    public event Action<Exception>? Failed;
    public ProcessLoopback(bool includeCurrentProcess = false)
    {
        worker = new(() => Run(includeCurrentProcess)) { IsBackground = true, Name = "SoundFunnel audio capture", Priority = ThreadPriority.Highest };
        worker.SetApartmentState(ApartmentState.MTA);
    }
    public void Start()
    {
        worker.Start();
        ready.Task.GetAwaiter().GetResult();
    }
    void Run(bool include)
    {
        IntPtr mmcss = AvSetMmThreadCharacteristics("Pro Audio", out _);
        try
        {
            using AudioClient client = Activate(include);
            using var samplesReady = new AutoResetEvent(false);
            client.Initialize(AudioClientShareMode.Shared,
                AudioClientStreamFlags.Loopback | AudioClientStreamFlags.EventCallback | AudioClientStreamFlags.AutoConvertPcm,
                0, 0, new WaveFormat(48000, 16, 2), Guid.Empty);
            client.SetEventHandle(samplesReady.SafeWaitHandle.DangerousGetHandle());
            var capture = client.AudioCaptureClient;
            client.Start(); ready.TrySetResult();
            try
            {
                long lastReal = long.MinValue / 2, lastEmit = 0;
                while (WaitHandle.WaitAny([stop, samplesReady], 10) != 0)
                {
                    bool captured = false;
                    while (!stop.WaitOne(0) && capture.GetNextPacketSize() > 0)
                    {
                        IntPtr pointer = capture.GetBuffer(out int frames, out var flags);
                        try
                        {
                            byte[] data = new byte[checked(frames * 4)];
                            if ((flags & AudioClientBufferFlags.Silent) == 0) Marshal.Copy(pointer, data, 0, data.Length);
                            Data?.Invoke(data); captured = true;
                        }
                        finally { capture.ReleaseBuffer(frames); }
                    }
                    long now = Environment.TickCount64;
                    if (captured) { lastReal = lastEmit = now; continue; }
                    // Windows delivers nothing while apps are quiet. Keep a continuous stream of silence for a
                    // while so the receiver can tell a pause in the sound from a late network.
                    if (now - lastReal >= SilenceGapMs && now - lastReal < SilenceHoldMs)
                        while (now - lastEmit >= 10) { Data?.Invoke(new byte[1920]); lastEmit += 10; }
                }
            }
            finally { client.Stop(); }
        }
        catch (Exception ex) { ready.TrySetException(ex); Failed?.Invoke(ex); }
        finally { if (mmcss != IntPtr.Zero) AvRevertMmThreadCharacteristics(mmcss); }
    }
    static AudioClient Activate(bool include)
    {
        if (!OperatingSystem.IsWindowsVersionAtLeast(10, 0, 20348))
            throw new PlatformNotSupportedException("PC 음소거와 동시 전송은 Windows 11 이상이 필요합니다.");
        IntPtr parameters = Marshal.AllocHGlobal(12);
        IntPtr variant = Marshal.AllocHGlobal(24);
        var completion = new Completion();
        try
        {
            Marshal.WriteInt32(parameters, 0, 1); // AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK
            Marshal.WriteInt32(parameters, 4, Environment.ProcessId);
            Marshal.WriteInt32(parameters, 8, include ? 0 : 1); // include/exclude this process tree
            for (int offset = 0; offset < 24; offset += 4) Marshal.WriteInt32(variant, offset, 0);
            Marshal.WriteInt16(variant, 65); // VT_BLOB
            Marshal.WriteInt32(variant, 8, 12);
            Marshal.WriteIntPtr(variant, IntPtr.Size == 8 ? 16 : 12, parameters);
            Guid iid = typeof(IAudioClient).GUID;
            Marshal.ThrowExceptionForHR(ActivateAudioInterfaceAsync("VAD\\Process_Loopback", ref iid, variant, completion, out var operation));
            try { return new AudioClient(completion.Result.Task.GetAwaiter().GetResult()); }
            finally { Marshal.ReleaseComObject(operation); }
        }
        finally { Marshal.FreeHGlobal(variant); Marshal.FreeHGlobal(parameters); GC.KeepAlive(completion); }
    }
    public void Dispose()
    {
        stop.Set();
        if (worker.IsAlive && worker != Thread.CurrentThread) worker.Join();
        stop.Dispose();
    }
    [DllImport("avrt.dll", CharSet = CharSet.Unicode)]
    static extern IntPtr AvSetMmThreadCharacteristics(string task, out int index);
    [DllImport("avrt.dll")]
    static extern bool AvRevertMmThreadCharacteristics(IntPtr handle);
    [DllImport("Mmdevapi.dll", ExactSpelling = true, CharSet = CharSet.Unicode)]
    static extern int ActivateAudioInterfaceAsync(string path, ref Guid iid, IntPtr parameters,
        ICompletion completion, out IOperation operation);
    [ComImport, Guid("72A22D78-CDE4-431D-B8CC-843A71199B6D"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IOperation
    {
        [PreserveSig] int GetActivateResult(out int result, [MarshalAs(UnmanagedType.IUnknown)] out object activated);
    }
    [Guid("41D949AB-9862-444A-80F6-C261334DA5EB"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown), ComVisible(true)]
    public interface ICompletion { [PreserveSig] int ActivateCompleted(IOperation operation); }
    [ComVisible(true), ClassInterface(ClassInterfaceType.None)]
    public sealed class Completion : ICompletion
    {
        public readonly TaskCompletionSource<IAudioClient> Result = new(TaskCreationOptions.RunContinuationsAsynchronously);
        public int ActivateCompleted(IOperation operation)
        {
            try {
                Marshal.ThrowExceptionForHR(operation.GetActivateResult(out int result, out object activated));
                Marshal.ThrowExceptionForHR(result); Result.TrySetResult((IAudioClient)activated);
            } catch (Exception ex) { Result.TrySetException(ex); }
            return 0;
        }
    }
}
