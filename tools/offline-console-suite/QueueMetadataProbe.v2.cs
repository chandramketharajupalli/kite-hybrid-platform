using System;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Text;

namespace KiteQueueMetadata
{
    // Only these two metadata fields are interpreted. All other native bytes remain opaque.
    [StructLayout(LayoutKind.Explicit, Size = 20)]
    internal struct InputRecordMetadata
    {
        [FieldOffset(0)] internal ushort EventType;
        [FieldOffset(4)] internal int KeyDown;
    }

    internal interface IQueueApi
    {
        IntPtr StandardInput();
        uint FileType(IntPtr handle);
        bool ConsoleMode(IntPtr handle, out uint mode);
        bool EventCount(IntPtr handle, out uint count);
        bool Peek(IntPtr handle, IntPtr buffer, uint capacity, out uint returned);
        int LastError { get; }
    }

    internal interface IElapsedClock { long Milliseconds { get; } }

    internal sealed class MonotonicClock : IElapsedClock
    {
        private readonly Stopwatch watch = Stopwatch.StartNew();
        public long Milliseconds { get { return watch.ElapsedMilliseconds; } }
    }

    internal sealed class Snapshot
    {
        internal string Status = "FAILED";
        internal string FailureStage = "API_UNAVAILABLE";
        internal string InputHandleType = "UNKNOWN";
        internal int NativeError;
        internal bool CountBeforeAvailable, CountAfterAvailable, PeekAttempted;
        internal bool BufferAllocated, BufferZeroed;
        internal uint CountBefore, CountAfter, Peeked;
        internal uint KeyDownRecords, KeyUpRecords, MouseRecords, WindowSizeRecords;
        internal uint FocusRecords, MenuRecords, UnknownRecords;
        internal long ElapsedMilliseconds;

        private static bool In(string value, params string[] choices)
        { foreach (string choice in choices) if (value == choice) return true; return false; }
        private static string B(bool value) { return value ? "true" : "false"; }
        private static string N(long value) { return value.ToString(CultureInfo.InvariantCulture); }
        internal string ToJson()
        {
            if (!In(Status, "FAILED", "OBSERVED", "NO_PEEK_EMPTY_AT_FIRST_COUNT", "PEEK_EMPTY_AT_CALL") ||
                !In(FailureStage, "", "INVALID_HANDLE", "NON_CONSOLE", "CONSOLE_MODE_FAILED",
                    "COUNT_BEFORE_FAILED", "PEEK_FAILED", "INVALID_RECORD_COUNT", "COUNT_AFTER_FAILED",
                    "API_UNAVAILABLE", "LAYOUT_MISMATCH", "DEADLINE_EXCEEDED", "INVALID_CLOCK") ||
                !In(InputHandleType, "UNKNOWN", "CHAR", "DISK", "PIPE", "OTHER") ||
                ElapsedMilliseconds < 0 || Peeked > Collector.Capacity ||
                (ulong)KeyDownRecords + KeyUpRecords + MouseRecords + WindowSizeRecords + FocusRecords + MenuRecords + UnknownRecords != Peeked)
                throw new InvalidOperationException("QUEUE_RESULT_PROTOCOL");
            StringBuilder b = new StringBuilder(900);
            b.Append("{\"Format\":\"NonConsumingQueueMetadata.v1\",\"Status\":\"").Append(Status)
             .Append("\",\"FailureStage\":\"").Append(FailureStage)
             .Append("\",\"InputHandleType\":\"").Append(InputHandleType).Append("\"")
             .Append(",\"NativeError\":").Append(N(NativeError))
             .Append(",\"CountBeforeAvailable\":").Append(B(CountBeforeAvailable))
             .Append(",\"CountAfterAvailable\":").Append(B(CountAfterAvailable))
             .Append(",\"CountBefore\":").Append(N(CountBefore))
             .Append(",\"CountAfter\":").Append(N(CountAfter))
             .Append(",\"CountsDiffer\":").Append(B(CountBeforeAvailable && CountAfterAvailable && CountBefore != CountAfter))
             .Append(",\"PeekCapacity\":").Append(N(Collector.Capacity))
             .Append(",\"PeekAttempted\":").Append(B(PeekAttempted))
             .Append(",\"Peeked\":").Append(N(Peeked))
             .Append(",\"CapacityReached\":").Append(B(Peeked == Collector.Capacity))
             .Append(",\"KeyDownRecords\":").Append(N(KeyDownRecords))
             .Append(",\"KeyUpRecords\":").Append(N(KeyUpRecords))
             .Append(",\"MouseRecords\":").Append(N(MouseRecords))
             .Append(",\"WindowSizeRecords\":").Append(N(WindowSizeRecords))
             .Append(",\"FocusRecords\":").Append(N(FocusRecords))
             .Append(",\"MenuRecords\":").Append(N(MenuRecords))
             .Append(",\"UnknownRecords\":").Append(N(UnknownRecords))
             .Append(",\"ElapsedMilliseconds\":").Append(N(ElapsedMilliseconds))
             .Append(",\"LogicalBudgetMilliseconds\":").Append(N(Collector.BudgetMilliseconds))
             .Append(",\"BufferAllocated\":").Append(B(BufferAllocated))
             .Append(",\"BufferZeroed\":").Append(B(BufferZeroed))
             .Append(",\"NativeRecordCopyPossible\":").Append(B(PeekAttempted))
             .Append(",\"Observation\":\"NON_ATOMIC_CAPPED_SNAPSHOT\"")
             .Append(",\"QueueConsumedByCollector\":false,\"QueueClearedByCollector\":false")
             .Append(",\"ModesChangedByCollector\":false,\"RawPayloadSerialized\":false")
             .Append(",\"RuntimeAuthorization\":false,\"CredentialPrompts\":0,\"AutomaticRetries\":0}");
            return b.ToString();
        }
    }

    internal static class Collector
    {
        internal const uint Capacity = 64;
        internal const int RecordBytes = 20;
        internal const long BudgetMilliseconds = 2000;

        private static Snapshot Fail(Snapshot r, string stage, int error)
        { r.Status = "FAILED"; r.FailureStage = stage; r.NativeError = error; return r; }

        private static bool CheckBudget(Snapshot r, IElapsedClock clock, ref long previous)
        {
            long now = clock.Milliseconds;
            if (now < 0 || now < previous) { Fail(r, "INVALID_CLOCK", 0); return false; }
            previous = now; r.ElapsedMilliseconds = now;
            if (now >= BudgetMilliseconds) { Fail(r, "DEADLINE_EXCEEDED", 0); return false; }
            return true;
        }

        private static void Zero(IntPtr buffer, int length)
        { for (int i = 0; i < length; i++) Marshal.WriteByte(buffer, i, 0); }

        // afterWipe is an internal offline-test witness, invoked only AFTER all bytes are zero.
        internal static Snapshot Capture(IQueueApi api, IElapsedClock clock, Action<IntPtr, int> afterWipe)
        {
            Snapshot r = new Snapshot();
            IntPtr buffer = IntPtr.Zero;
            int byteLength = checked((int)Capacity * RecordBytes);
            long previous = 0;
            try
            {
                if (Marshal.SizeOf(typeof(InputRecordMetadata)) != RecordBytes ||
                    Marshal.OffsetOf(typeof(InputRecordMetadata), "EventType").ToInt32() != 0 ||
                    Marshal.OffsetOf(typeof(InputRecordMetadata), "KeyDown").ToInt32() != 4)
                    return Fail(r, "LAYOUT_MISMATCH", 0);
                if (!CheckBudget(r, clock, ref previous)) return r;
                IntPtr input = api.StandardInput();
                if (!CheckBudget(r, clock, ref previous)) return r;
                if (input == IntPtr.Zero || input == new IntPtr(-1)) return Fail(r, "INVALID_HANDLE", 0);
                uint type = api.FileType(input);
                r.InputHandleType = type == 2 ? "CHAR" : type == 1 ? "DISK" : type == 3 ? "PIPE" : type == 0 ? "UNKNOWN" : "OTHER";
                if (!CheckBudget(r, clock, ref previous)) return r;
                if (type != 2) return Fail(r, "NON_CONSOLE", 0);
                uint mode;
                bool modeOk = api.ConsoleMode(input, out mode);
                int error = modeOk ? 0 : api.LastError;
                if (!CheckBudget(r, clock, ref previous)) return r;
                if (!modeOk) return Fail(r, "CONSOLE_MODE_FAILED", error);
                uint count;
                bool countOk = api.EventCount(input, out count);
                error = countOk ? 0 : api.LastError;
                if (!CheckBudget(r, clock, ref previous)) return r;
                if (!countOk) return Fail(r, "COUNT_BEFORE_FAILED", error);
                r.CountBefore = count; r.CountBeforeAvailable = true;
                if (count > 0)
                {
                    buffer = Marshal.AllocHGlobal(byteLength);
                    r.BufferAllocated = true;
                    Zero(buffer, byteLength);
                    uint returned;
                    r.PeekAttempted = true;
                    bool peekOk = api.Peek(input, buffer, Capacity, out returned);
                    error = peekOk ? 0 : api.LastError;
                    if (!CheckBudget(r, clock, ref previous)) return r;
                    if (!peekOk) return Fail(r, "PEEK_FAILED", error);
                    if (returned > Capacity) return Fail(r, "INVALID_RECORD_COUNT", 0);
                    // Inspect ONLY the metadata offsets in the returned prefix, never union payloads.
                    for (uint i = 0; i < returned; i++)
                    {
                        int offset = checked((int)i * RecordBytes);
                        ushort eventType = unchecked((ushort)Marshal.ReadInt16(buffer, offset));
                        switch (eventType)
                        {
                            case 1:
                                if (Marshal.ReadInt32(buffer, offset + 4) != 0) r.KeyDownRecords++;
                                else r.KeyUpRecords++;
                                break;
                            case 2: r.MouseRecords++; break;
                            case 4: r.WindowSizeRecords++; break;
                            case 8: r.MenuRecords++; break;
                            case 16: r.FocusRecords++; break;
                            default: r.UnknownRecords++; break;
                        }
                        r.Peeked++;
                    }
                }
                countOk = api.EventCount(input, out count);
                error = countOk ? 0 : api.LastError;
                if (!CheckBudget(r, clock, ref previous)) return r;
                if (!countOk) return Fail(r, "COUNT_AFTER_FAILED", error);
                r.CountAfter = count; r.CountAfterAvailable = true;
                r.Status = r.CountBefore == 0 ? "NO_PEEK_EMPTY_AT_FIRST_COUNT" : r.Peeked == 0 ? "PEEK_EMPTY_AT_CALL" : "OBSERVED";
                r.FailureStage = ""; r.NativeError = 0;
                return r;
            }
            catch (Exception) { return Fail(r, "API_UNAVAILABLE", 0); }
            finally
            {
                if (buffer != IntPtr.Zero)
                {
                    // If zeroing catastrophically fails, do not return this memory to the allocator.
                    Zero(buffer, byteLength);
                    r.BufferZeroed = true;
                    try { if (afterWipe != null) afterWipe(buffer, byteLength); }
                    finally { Marshal.FreeHGlobal(buffer); }
                }
            }
        }

        internal static Snapshot CaptureLiveOnce()
        { return Capture(new NativeQueueApi(), new MonotonicClock(), null); }
    }

    internal sealed class NativeQueueApi : IQueueApi
    {
        [DllImport("kernel32.dll", EntryPoint = "GetStdHandle", SetLastError = true)]
        private static extern IntPtr GetStdHandle(int kind);
        [DllImport("kernel32.dll", EntryPoint = "GetFileType", SetLastError = true)]
        private static extern uint GetFileType(IntPtr handle);
        [DllImport("kernel32.dll", EntryPoint = "GetConsoleMode", SetLastError = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool GetConsoleMode(IntPtr handle, out uint mode);
        [DllImport("kernel32.dll", EntryPoint = "GetNumberOfConsoleInputEvents", SetLastError = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool GetNumberOfConsoleInputEvents(IntPtr handle, out uint count);
        [DllImport("kernel32.dll", EntryPoint = "PeekConsoleInputW", SetLastError = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool PeekConsoleInputW(IntPtr handle, IntPtr buffer, uint capacity, out uint returned);
        public IntPtr StandardInput() { return GetStdHandle(-10); }
        public uint FileType(IntPtr h) { return GetFileType(h); }
        public bool ConsoleMode(IntPtr h, out uint mode) { return GetConsoleMode(h, out mode); }
        public bool EventCount(IntPtr h, out uint count) { return GetNumberOfConsoleInputEvents(h, out count); }
        public bool Peek(IntPtr h, IntPtr b, uint cap, out uint read) { return PeekConsoleInputW(h, b, cap, out read); }
        public int LastError { get { return Marshal.GetLastWin32Error(); } }
        // The standard handle is borrowed. This type deliberately contains no close/replace operation.
    }

    internal static class QueueProgram
    {
        private const string EvidenceRoot = "D:\\Yogendra\\kite-hybrid-platform\\apps\\trading-core\\target\\phase-14.60n09-queue-preparation-01";
        private const string OwnerSid = "S-1-5-21-3594510421-3482233528-791799643-1001";

        private static void CheckEvidenceScope()
        {
            WindowsIdentity identity = WindowsIdentity.GetCurrent();
            if (identity.User.Value != OwnerSid ||
                new WindowsPrincipal(identity).IsInRole(WindowsBuiltInRole.Administrator) ||
                !Environment.Is64BitProcess || !Environment.UserInteractive)
                throw new InvalidOperationException("QUEUE_OWNER_SCOPE_REJECTED");
            DirectoryInfo node = new DirectoryInfo(EvidenceRoot);
            while (node != null)
            {
                if (!node.Exists || (node.Attributes & FileAttributes.ReparsePoint) != 0)
                    throw new InvalidOperationException("QUEUE_EVIDENCE_SCOPE_REJECTED");
                node = node.Parent;
            }
            RequirePrivateDirectoryAcl(Directory.GetAccessControl(EvidenceRoot));
        }

        internal static void RequirePrivateDirectoryAcl(DirectorySecurity acl)
        {
            if (!acl.AreAccessRulesProtected || acl.GetOwner(typeof(SecurityIdentifier)).Value != OwnerSid)
                throw new InvalidOperationException("QUEUE_EVIDENCE_SCOPE_REJECTED");
            AuthorizationRuleCollection rules = acl.GetAccessRules(true, true, typeof(SecurityIdentifier));
            if (rules.Count != 2) throw new InvalidOperationException("QUEUE_EVIDENCE_SCOPE_REJECTED");
            bool owner = false, system = false;
            foreach (FileSystemAccessRule rule in rules)
            {
                string sid = rule.IdentityReference.Value;
                if (rule.InheritanceFlags != (InheritanceFlags.ContainerInherit | InheritanceFlags.ObjectInherit) ||
                    rule.PropagationFlags != PropagationFlags.None ||
                    rule.IsInherited || rule.AccessControlType != AccessControlType.Allow ||
                    rule.FileSystemRights != FileSystemRights.FullControl || (sid != OwnerSid && sid != "S-1-5-18"))
                    throw new InvalidOperationException("QUEUE_EVIDENCE_SCOPE_REJECTED");
                if (sid == OwnerSid) owner = true; else system = true;
            }
            if (!owner || !system) throw new InvalidOperationException("QUEUE_EVIDENCE_SCOPE_REJECTED");
        }

        internal static void RequirePrivateFileAcl(FileSecurity acl)
        {
            if (acl.GetOwner(typeof(SecurityIdentifier)).Value != OwnerSid)
                throw new InvalidOperationException("QUEUE_EVIDENCE_SCOPE_REJECTED");
            AuthorizationRuleCollection rules = acl.GetAccessRules(true, true, typeof(SecurityIdentifier));
            if (rules.Count != 2) throw new InvalidOperationException("QUEUE_EVIDENCE_SCOPE_REJECTED");
            bool owner = false, system = false;
            foreach (FileSystemAccessRule rule in rules)
            {
                string sid = rule.IdentityReference.Value;
                if (rule.InheritanceFlags != InheritanceFlags.None || rule.PropagationFlags != PropagationFlags.None ||
                    rule.AccessControlType != AccessControlType.Allow || rule.FileSystemRights != FileSystemRights.FullControl ||
                    (sid != OwnerSid && sid != "S-1-5-18"))
                    throw new InvalidOperationException("QUEUE_EVIDENCE_SCOPE_REJECTED");
                if (sid == OwnerSid) owner = true; else system = true;
            }
            if (!owner || !system) throw new InvalidOperationException("QUEUE_EVIDENCE_SCOPE_REJECTED");
        }

        private static void WriteLine(FileStream stream, string line)
        {
            byte[] bytes = new UTF8Encoding(false).GetBytes(line + "\n");
            stream.Write(bytes, 0, bytes.Length); stream.Flush(true);
        }

        private static int Main(string[] args)
        {
            if (args.Length != 1 || args[0] != "--capture-once")
            {
                Console.WriteLine("{\"Format\":\"NonConsumingQueueMetadata.v1\",\"Status\":\"PREPARED_ONLY\",\"CaptureAttempted\":false}");
                return 64;
            }
            try
            {
                CheckEvidenceScope();
                string fileName = "queue-capture-" + Guid.NewGuid().ToString("N") + ".jsonl";
                string path = Path.Combine(EvidenceRoot, fileName);
                using (FileStream stream = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.Read))
                {
                    RequirePrivateFileAcl(File.GetAccessControl(path));
                    Process self = Process.GetCurrentProcess();
                    WriteLine(stream, "{\"Format\":\"NonConsumingQueueEntry.v1\",\"Status\":\"BEGIN\",\"ProcessId\":" +
                        self.Id.ToString(CultureInfo.InvariantCulture) + ",\"StartTicks\":" +
                        self.StartTime.ToUniversalTime().Ticks.ToString(CultureInfo.InvariantCulture) +
                        ",\"RuntimeAuthorization\":false}");
                    // Only this explicit mode reaches live input metadata; never used by offline tests.
                    Snapshot result = Collector.CaptureLiveOnce();
                    string json = result.ToJson();
                    WriteLine(stream, json);
                    Console.WriteLine(json);
                    Console.WriteLine("QUEUE_EVIDENCE_FILE=" + fileName);
                    return result.Status == "FAILED" ? 2 : 0;
                }
            }
            catch (Exception)
            {
                Console.WriteLine("{\"Format\":\"NonConsumingQueueMetadata.v1\",\"Status\":\"FAILED\",\"FailureStage\":\"API_UNAVAILABLE\",\"RuntimeAuthorization\":false}");
                return 2;
            }
        }
    }
}
