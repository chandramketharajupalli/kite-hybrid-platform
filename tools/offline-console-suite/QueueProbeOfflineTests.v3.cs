using System;
using System.Collections.Generic;
using System.Reflection;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;

namespace KiteQueueMetadata
{
    // Offline only. Every Capture call below receives FakeQueueApi, never NativeQueueApi.
    internal static class QueueOfflineTests
    {
        private sealed class Case
        {
            internal readonly string Name;
            internal readonly Action Body;
            internal Case(string name, Action body) { Name = name; Body = body; }
        }

        private sealed class FixedClock : IElapsedClock
        {
            private readonly long value;
            internal FixedClock(long value) { this.value = value; }
            public long Milliseconds { get { return value; } }
        }

        private sealed class SequenceClock : IElapsedClock
        {
            private readonly long[] values;
            private int index;
            internal SequenceClock(params long[] values) { this.values = values; }
            public long Milliseconds
            {
                get
                {
                    int current = index++;
                    return values[Math.Min(current, values.Length - 1)];
                }
            }
        }

        private sealed class ThrowingClock : IElapsedClock
        {
            public long Milliseconds { get { throw new InvalidOperationException("SYNTHETIC_CLOCK_ONLY"); } }
        }

        private sealed class DeadlineAfterPeekClock : IElapsedClock
        {
            private readonly FakeQueueApi api;
            internal DeadlineAfterPeekClock(FakeQueueApi api) { this.api = api; }
            public long Milliseconds
            {
                get { return api.PeekCalls == 0 ? 0 : Collector.BudgetMilliseconds; }
            }
        }

        private sealed class Record
        {
            internal readonly ushort Type;
            internal readonly int Down;
            internal Record(ushort type, int down) { Type = type; Down = down; }
        }

        private sealed class FakeQueueApi : IQueueApi
        {
            internal IntPtr Input = new IntPtr(123);
            internal uint Type = 2;
            internal bool ModeSucceeded = true;
            internal bool BeforeSucceeded = true;
            internal bool AfterSucceeded = true;
            internal bool PeekSucceeded = true;
            internal uint Before = 1;
            internal uint After = 1;
            internal uint Reported = 1;
            internal int Error = 5;
            internal byte Poison = 0xA7;
            internal string ThrowAt = "";
            internal Record[] Records = new Record[] { new Record(1, 1) };
            internal readonly List<string> Calls = new List<string>();
            internal int CountCalls;
            internal int PeekCalls;
            internal int ErrorReads;
            internal IntPtr LastBuffer;
            internal uint LastCapacity;
            internal bool BeforeErrorRead = true;
            private string lastCall = "";

            private void Call(string name)
            {
                Calls.Add(name);
                lastCall = name;
                if (ThrowAt == name)
                    throw new InvalidOperationException("SYNTHETIC_API_ONLY");
            }

            public IntPtr StandardInput() { Call("StandardInput"); return Input; }
            public uint FileType(IntPtr handle)
            {
                Call("FileType"); Equal(Input, handle, "file_type_handle"); return Type;
            }
            public bool ConsoleMode(IntPtr handle, out uint mode)
            {
                Call("ConsoleMode"); Equal(Input, handle, "mode_handle"); mode = 0x0017;
                return ModeSucceeded;
            }
            public bool EventCount(IntPtr handle, out uint count)
            {
                CountCalls++;
                Call(CountCalls == 1 ? "CountBefore" : "CountAfter");
                Equal(Input, handle, "count_handle");
                count = CountCalls == 1 ? Before : After;
                return CountCalls == 1 ? BeforeSucceeded : AfterSucceeded;
            }
            public bool Peek(IntPtr handle, IntPtr buffer, uint capacity, out uint count)
            {
                PeekCalls++;
                LastBuffer = buffer;
                LastCapacity = capacity;
                Equal(Input, handle, "peek_handle");
                True(buffer != IntPtr.Zero, "peek_nonzero_buffer");
                Equal(Collector.Capacity, capacity, "peek_fixed_capacity");
                int bytes = checked((int)capacity * Collector.RecordBytes);
                for (int i = 0; i < bytes; i++) Marshal.WriteByte(buffer, i, Poison);
                for (int i = 0; i < Records.Length && i < (int)capacity; i++)
                {
                    int offset = i * Collector.RecordBytes;
                    Marshal.WriteInt16(buffer, offset, unchecked((short)Records[i].Type));
                    Marshal.WriteInt32(buffer, offset + 4, Records[i].Down);
                }
                Call("Peek");
                count = Reported;
                return PeekSucceeded;
            }
            public int LastError
            {
                get
                {
                    ErrorReads++;
                    BeforeErrorRead = BeforeErrorRead &&
                        (lastCall == "ConsoleMode" || lastCall == "CountBefore" ||
                         lastCall == "Peek" || lastCall == "CountAfter" ||
                         lastCall == "StandardInput" || lastCall == "FileType");
                    if (ThrowAt == "LastError")
                        throw new InvalidOperationException("SYNTHETIC_ERROR_ONLY");
                    Calls.Add("LastError");
                    return Error;
                }
            }
        }

        private sealed class WipeCheck
        {
            internal int Observations;
            internal bool AllZero = true;
            internal bool ExpectedLength = true;
            internal IntPtr Buffer;
            internal void Observe(IntPtr pointer, int bytes)
            {
                Observations++;
                Buffer = pointer;
                ExpectedLength = ExpectedLength && bytes == (int)Collector.Capacity * Collector.RecordBytes;
                for (int i = 0; i < bytes; i++)
                    AllZero = AllZero && Marshal.ReadByte(pointer, i) == 0;
            }
        }

        private static void True(bool condition, string code)
        {
            if (!condition) throw new InvalidOperationException(code);
        }
        private static void Equal<T>(T expected, T actual, string code)
        {
            if (!EqualityComparer<T>.Default.Equals(expected, actual))
                throw new InvalidOperationException(code);
        }
        private static Snapshot Capture(FakeQueueApi api, IElapsedClock clock, out WipeCheck wipe)
        {
            wipe = new WipeCheck();
            return Collector.Capture(api, clock, wipe.Observe);
        }
        private static Snapshot Capture(FakeQueueApi api, out WipeCheck wipe)
        {
            return Capture(api, new FixedClock(0), out wipe);
        }
        private static void Wiped(FakeQueueApi api, Snapshot result, WipeCheck wipe)
        {
            True(result.BufferAllocated, "buffer_allocated");
            True(result.BufferZeroed, "buffer_marked_zeroed");
            Equal(1, wipe.Observations, "one_wipe_observation");
            True(wipe.ExpectedLength, "wipe_length");
            True(wipe.AllZero, "wipe_before_free");
            Equal(api.LastBuffer, wipe.Buffer, "same_private_buffer");
        }
        private static void Failed(Snapshot result, string stage)
        {
            Equal("FAILED", result.Status, "failed_status");
            Equal(stage, result.FailureStage, "failure_stage");
        }
        private static uint Sum(Snapshot result)
        {
            return result.KeyDownRecords + result.KeyUpRecords + result.MouseRecords +
                result.WindowSizeRecords + result.FocusRecords + result.MenuRecords + result.UnknownRecords;
        }

        private static void Layout()
        {
            Equal(20, Collector.RecordBytes, "record_bytes");
            Equal((uint)64, Collector.Capacity, "capacity");
            Equal(2000L, Collector.BudgetMilliseconds, "budget");
            Equal(20, Marshal.SizeOf(typeof(InputRecordMetadata)), "native_size");
            Equal(new IntPtr(0), Marshal.OffsetOf(typeof(InputRecordMetadata), "EventType"), "event_offset");
            Equal(new IntPtr(4), Marshal.OffsetOf(typeof(InputRecordMetadata), "KeyDown"), "bool32_offset");
            Equal(typeof(ushort), typeof(InputRecordMetadata).GetField("EventType",
                BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic).FieldType, "event_type");
            Equal(typeof(int), typeof(InputRecordMetadata).GetField("KeyDown",
                BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic).FieldType, "bool32_type");
            Equal(2, typeof(InputRecordMetadata).GetFields(BindingFlags.Instance | BindingFlags.Public |
                BindingFlags.NonPublic | BindingFlags.DeclaredOnly).Length, "only_metadata_fields_exposed");
        }

        private static void MixedEvents()
        {
            FakeQueueApi api = new FakeQueueApi();
            api.Before = api.After = api.Reported = 8;
            api.Records = new Record[] {
                new Record(1, 1), new Record(1, 0), new Record(1, -1),
                new Record(2, -1), new Record(4, 1), new Record(16, 1),
                new Record(8, 1), new Record(0x80, 1) };
            WipeCheck wipe;
            Snapshot result = Capture(api, out wipe);
            Equal("OBSERVED", result.Status, "mixed_status");
            Equal((uint)2, result.KeyDownRecords, "mixed_down");
            Equal((uint)1, result.KeyUpRecords, "mixed_up");
            Equal((uint)1, result.MouseRecords, "mixed_mouse");
            Equal((uint)1, result.WindowSizeRecords, "mixed_window");
            Equal((uint)1, result.FocusRecords, "mixed_focus");
            Equal((uint)1, result.MenuRecords, "mixed_menu");
            Equal((uint)1, result.UnknownRecords, "mixed_unknown");
            Equal(result.Peeked, Sum(result), "mixed_sum");
            Equal(1, api.PeekCalls, "one_peek");
            Equal(2, api.CountCalls, "two_count_observations");
            True(result.CountBeforeAvailable && result.CountAfterAvailable, "count_availability");
            Equal((uint)8, result.CountBefore, "before_count");
            Equal((uint)8, result.CountAfter, "after_count");
            Wiped(api, result, wipe);
        }

        private static void NonzeroBool()
        {
            FakeQueueApi api = new FakeQueueApi();
            api.Before = api.After = api.Reported = 3;
            api.Records = new Record[] { new Record(1, 2), new Record(1, Int32.MinValue), new Record(1, 0) };
            WipeCheck wipe;
            Snapshot result = Capture(api, out wipe);
            Equal((uint)2, result.KeyDownRecords, "all_nonzero_bool_down");
            Equal((uint)1, result.KeyUpRecords, "zero_bool_up");
            Wiped(api, result, wipe);
        }

        private static void EmptyFirstCount()
        {
            FakeQueueApi api = new FakeQueueApi();
            api.Before = api.After = api.Reported = 0;
            WipeCheck wipe;
            Snapshot result = Capture(api, out wipe);
            Equal("NO_PEEK_EMPTY_AT_FIRST_COUNT", result.Status, "empty_first_status");
            Equal(0, api.PeekCalls, "empty_no_peek");
            True(!result.PeekAttempted && !result.BufferAllocated && !result.BufferZeroed, "empty_no_buffer");
            Equal(0, wipe.Observations, "empty_no_wipe");
            Equal((uint)0, Sum(result), "empty_counts");
            Equal(2, api.CountCalls, "empty_has_second_count");
            True(result.CountAfterAvailable, "empty_after_available");
            api = new FakeQueueApi();
            api.Before = 0; api.After = 3;
            result = Capture(api, out wipe);
            Equal("NO_PEEK_EMPTY_AT_FIRST_COUNT", result.Status, "empty_then_arrival_status");
            Equal((uint)3, result.CountAfter, "empty_then_arrival_after");
            Equal(0, api.PeekCalls, "empty_then_arrival_no_retry");
            True(result.ToJson().Contains("\"CountsDiffer\":true"), "empty_then_arrival_labeled_observation");
        }

        private static void QueueEmptiedBeforePeek()
        {
            FakeQueueApi api = new FakeQueueApi();
            api.Before = 3; api.After = 0; api.Reported = 0;
            WipeCheck wipe;
            Snapshot result = Capture(api, out wipe);
            Equal("PEEK_EMPTY_AT_CALL", result.Status, "empty_at_peek_status");
            Equal((uint)3, result.CountBefore, "empty_at_peek_before");
            Equal((uint)0, result.Peeked, "empty_at_peek_returned");
            Equal((uint)0, Sum(result), "empty_at_peek_no_tail_parse");
            Equal(1, api.PeekCalls, "empty_at_peek_no_retry");
            Wiped(api, result, wipe);
        }

        private static void ConcurrentArrivalAndDeparture()
        {
            FakeQueueApi api = new FakeQueueApi();
            api.Before = 1; api.Reported = 2; api.After = 4;
            api.Records = new Record[] { new Record(1, 1), new Record(1, 0) };
            WipeCheck wipe;
            Snapshot result = Capture(api, out wipe);
            Equal("OBSERVED", result.Status, "arrival_status");
            Equal((uint)1, result.CountBefore, "arrival_before");
            Equal((uint)2, result.Peeked, "arrival_peek");
            Equal((uint)4, result.CountAfter, "arrival_after");
            Equal(1, api.PeekCalls, "arrival_no_retry");
            Wiped(api, result, wipe);
            api = new FakeQueueApi();
            api.Before = 7; api.Reported = 1; api.After = 0;
            result = Capture(api, out wipe);
            Equal("OBSERVED", result.Status, "departure_status");
            Equal((uint)7, result.CountBefore, "departure_before");
            Equal((uint)0, result.CountAfter, "departure_after");
            Wiped(api, result, wipe);
        }

        private static void FixedCapAndTailIgnored()
        {
            FakeQueueApi api = new FakeQueueApi();
            api.Before = UInt32.MaxValue; api.After = 999; api.Reported = 64;
            api.Records = new Record[64];
            for (int i = 0; i < api.Records.Length; i++) api.Records[i] = new Record(1, i % 2);
            WipeCheck wipe;
            Snapshot result = Capture(api, out wipe);
            Equal("OBSERVED", result.Status, "cap_status");
            Equal((uint)64, result.Peeked, "cap_peeked");
            Equal((uint)32, result.KeyDownRecords, "cap_down");
            Equal((uint)32, result.KeyUpRecords, "cap_up");
            Equal((uint)64, api.LastCapacity, "capacity_not_queue_size");
            Equal(1, api.PeekCalls, "cap_no_retry");
            Wiped(api, result, wipe);
            api.Before = api.After = api.Reported = 1;
            api.Records[0] = new Record(2, 1);
            result = Capture(api, out wipe);
            Equal((uint)1, result.MouseRecords, "prefix_mouse");
            Equal((uint)0, result.KeyDownRecords + result.KeyUpRecords, "tail_not_parsed");
            Equal((uint)1, Sum(result), "prefix_only");
            Wiped(api, result, wipe);
        }

        private static void InvalidHandles()
        {
            foreach (IntPtr handle in new IntPtr[] { IntPtr.Zero, new IntPtr(-1) })
            {
                FakeQueueApi api = new FakeQueueApi(); api.Input = handle;
                WipeCheck wipe;
                Snapshot result = Capture(api, out wipe);
                Failed(result, "INVALID_HANDLE");
                Equal(0, api.PeekCalls, "invalid_no_peek");
                True(!api.Calls.Contains("FileType"), "invalid_no_type_query");
                Equal(0, wipe.Observations, "invalid_no_buffer");
            }
        }

        private static void NonConsoleTypes()
        {
            foreach (uint type in new uint[] { 0, 1, 3, 0x8002, UInt32.MaxValue })
            {
                FakeQueueApi api = new FakeQueueApi(); api.Type = type;
                WipeCheck wipe;
                Snapshot result = Capture(api, out wipe);
                Failed(result, "NON_CONSOLE");
                Equal(0, api.PeekCalls, "nonconsole_no_peek");
                Equal(0, api.CountCalls, "nonconsole_no_count");
                Equal(0, wipe.Observations, "nonconsole_no_buffer");
            }
        }

        private static void BooleanApiFailures()
        {
            foreach (string stage in new string[] { "CONSOLE_MODE_FAILED", "COUNT_BEFORE_FAILED", "PEEK_FAILED", "COUNT_AFTER_FAILED" })
            {
                FakeQueueApi api = new FakeQueueApi();
                if (stage == "CONSOLE_MODE_FAILED") api.ModeSucceeded = false;
                if (stage == "COUNT_BEFORE_FAILED") api.BeforeSucceeded = false;
                if (stage == "PEEK_FAILED") api.PeekSucceeded = false;
                if (stage == "COUNT_AFTER_FAILED") api.AfterSucceeded = false;
                WipeCheck wipe;
                Snapshot result = Capture(api, out wipe);
                Failed(result, stage);
                Equal(5, result.NativeError, "native_error_number");
                True(api.ErrorReads >= 1 && api.BeforeErrorRead, "error_capture");
                True(api.PeekCalls <= 1 && api.CountCalls <= 2, "failure_no_retries");
                string failedCall = stage == "CONSOLE_MODE_FAILED" ? "ConsoleMode" :
                    stage == "COUNT_BEFORE_FAILED" ? "CountBefore" :
                    stage == "PEEK_FAILED" ? "Peek" : "CountAfter";
                int position = api.Calls.IndexOf(failedCall);
                True(position >= 0 && position + 1 < api.Calls.Count && api.Calls[position + 1] == "LastError",
                    "last_error_immediate");
                if (stage == "PEEK_FAILED" || stage == "COUNT_AFTER_FAILED") Wiped(api, result, wipe);
                else Equal(0, wipe.Observations, "preallocation_failure_no_buffer");
            }
        }

        private static void InvalidReturnedCount()
        {
            foreach (uint reported in new uint[] { 65, UInt32.MaxValue })
            {
                FakeQueueApi api = new FakeQueueApi(); api.Reported = reported;
                WipeCheck wipe;
                Snapshot result = Capture(api, out wipe);
                Failed(result, "INVALID_RECORD_COUNT");
                Equal((uint)0, Sum(result), "invalid_count_no_parse");
                Equal(1, api.PeekCalls, "invalid_count_no_retry");
                Wiped(api, result, wipe);
            }
        }

        private static void ApiExceptionsAndCleanup()
        {
            foreach (string method in new string[] { "StandardInput", "FileType", "ConsoleMode", "CountBefore", "Peek", "CountAfter" })
            {
                FakeQueueApi api = new FakeQueueApi(); api.ThrowAt = method;
                WipeCheck wipe;
                Snapshot result = Capture(api, out wipe);
                Failed(result, "API_UNAVAILABLE");
                True(api.PeekCalls <= 1 && api.CountCalls <= 2, "exception_no_retry");
                if (method == "Peek" || method == "CountAfter") Wiped(api, result, wipe);
                else Equal(0, wipe.Observations, "early_exception_no_buffer");
                True(result.ToJson().IndexOf("SYNTHETIC_API_ONLY", StringComparison.Ordinal) < 0,
                    "exception_message_not_serialized");
            }
            FakeQueueApi failingErrorApi = new FakeQueueApi();
            failingErrorApi.BeforeSucceeded = false;
            failingErrorApi.ThrowAt = "LastError";
            WipeCheck errorWipe;
            Snapshot errorResult = Capture(failingErrorApi, out errorWipe);
            Failed(errorResult, "API_UNAVAILABLE");
            Equal(0, failingErrorApi.PeekCalls, "error_getter_no_retry");
        }

        private static void ClockGates()
        {
            WipeCheck wipe;
            FakeQueueApi api = new FakeQueueApi();
            Snapshot result = Capture(api, new FixedClock(-1), out wipe);
            Failed(result, "INVALID_CLOCK");
            Equal(0, api.PeekCalls, "negative_clock_no_peek");
            api = new FakeQueueApi();
            result = Capture(api, new SequenceClock(10, 9, 9, 9), out wipe);
            Failed(result, "INVALID_CLOCK");
            True(api.PeekCalls <= 1, "decreasing_clock_no_retry");
            api = new FakeQueueApi();
            result = Capture(api, new SequenceClock(0, Collector.BudgetMilliseconds + 1), out wipe);
            Failed(result, "DEADLINE_EXCEEDED");
            Equal(0, api.PeekCalls, "deadline_before_peek");
            api = new FakeQueueApi();
            result = Capture(api, new DeadlineAfterPeekClock(api), out wipe);
            Failed(result, "DEADLINE_EXCEEDED");
            Equal(1, api.PeekCalls, "deadline_after_single_peek");
            Equal((uint)0, result.Peeked, "deadline_no_parse");
            Wiped(api, result, wipe);
            api = new FakeQueueApi();
            result = Capture(api, new ThrowingClock(), out wipe);
            Failed(result, "API_UNAVAILABLE");
            Equal(0, api.PeekCalls, "clock_exception_no_peek");
        }

        private static void PoisonedPayloadDoesNotAffectJson()
        {
            FakeQueueApi first = new FakeQueueApi();
            first.Before = first.After = first.Reported = 3;
            first.Records = new Record[] { new Record(1, 1), new Record(1, 0), new Record(2, 0) };
            first.Poison = 0x11;
            FakeQueueApi second = new FakeQueueApi();
            second.Before = second.After = second.Reported = 3;
            second.Records = first.Records;
            second.Poison = 0xEF;
            WipeCheck firstWipe, secondWipe;
            Snapshot firstResult = Capture(first, out firstWipe);
            Snapshot secondResult = Capture(second, out secondWipe);
            Equal(firstResult.ToJson(), secondResult.ToJson(), "nonmetadata_payload_invariance");
            Wiped(first, firstResult, firstWipe);
            Wiped(second, secondResult, secondWipe);
        }

        private static void JsonAllowlist()
        {
            HashSet<string> allowed = new HashSet<string>(StringComparer.Ordinal) {
                "Format", "Status", "FailureStage", "InputHandleType", "NativeError",
                "CountBeforeAvailable", "CountAfterAvailable", "PeekAttempted", "BufferAllocated", "BufferZeroed",
                "CountBefore", "CountAfter", "Peeked", "KeyDownRecords", "KeyUpRecords", "MouseRecords",
                "WindowSizeRecords", "FocusRecords", "MenuRecords", "UnknownRecords", "ElapsedMilliseconds",
                "CountsDiffer", "PeekCapacity", "CapacityReached", "LogicalBudgetMilliseconds",
                "NativeRecordCopyPossible", "Observation", "QueueConsumedByCollector", "QueueClearedByCollector",
                "ModesChangedByCollector", "RawPayloadSerialized", "AutomaticRetries", "CredentialPrompts", "RuntimeAuthorization"
            };
            FakeQueueApi api = new FakeQueueApi();
            WipeCheck wipe;
            Snapshot result = Capture(api, out wipe);
            string json = result.ToJson();
            True(json.StartsWith("{", StringComparison.Ordinal) && json.EndsWith("}", StringComparison.Ordinal), "json_object");
            HashSet<string> present = new HashSet<string>(StringComparer.Ordinal);
            foreach (Match match in Regex.Matches(json, "\"([A-Za-z][A-Za-z0-9]*)\"\\s*:"))
            {
                string name = match.Groups[1].Value;
                True(allowed.Contains(name), "json_allowlisted_key");
                True(present.Add(name), "json_unique_keys");
            }
            True(present.Contains("Format") && present.Contains("Status"), "json_required_keys");
            Equal(allowed.Count, present.Count, "json_exact_key_set");
            foreach (string prohibited in new string[] { "UnicodeChar", "AsciiChar", "VirtualKey", "ScanCode",
                "ControlKeyState", "RepeatCount", "Coordinates", "RawRecords", "InputRecords", "SYNTHETIC_" })
                True(json.IndexOf(prohibited, StringComparison.OrdinalIgnoreCase) < 0, "json_no_sensitive_field");
            Wiped(api, result, wipe);
        }

        private static void UnknownTypesStayOpaque()
        {
            FakeQueueApi api = new FakeQueueApi();
            api.Before = api.After = api.Reported = 4;
            api.Records = new Record[] {
                new Record(0, Int32.MinValue), new Record(3, Int32.MaxValue),
                new Record(5, -1), new Record(UInt16.MaxValue, 1)
            };
            WipeCheck wipe;
            Snapshot result = Capture(api, out wipe);
            Equal("OBSERVED", result.Status, "unknown_type_status");
            Equal((uint)4, result.UnknownRecords, "unknown_type_count");
            Equal((uint)0, result.KeyDownRecords + result.KeyUpRecords + result.MouseRecords +
                result.WindowSizeRecords + result.FocusRecords + result.MenuRecords, "unknown_not_flags");
            Wiped(api, result, wipe);
        }

        private const string ExpectedOwnerSid = "S-1-5-21-3594510421-3482233528-791799643-1001";
        private const string ExpectedSystemSid = "S-1-5-18";
        private const string UnexpectedSid = "S-1-5-32-545";
        private static readonly InheritanceFlags DirectoryInheritance =
            InheritanceFlags.ContainerInherit | InheritanceFlags.ObjectInherit;

        private static FileSystemAccessRule SyntheticRule(string sid, FileSystemRights rights,
            InheritanceFlags inheritance, PropagationFlags propagation, AccessControlType access)
        {
            return new FileSystemAccessRule(new SecurityIdentifier(sid), rights, inheritance, propagation, access);
        }
        private static DirectorySecurity SyntheticDirectoryAcl(InheritanceFlags ownerInheritance,
            PropagationFlags ownerPropagation, FileSystemRights ownerRights, bool includeSystem)
        {
            DirectorySecurity acl = new DirectorySecurity();
            acl.SetAccessRuleProtection(true, false);
            acl.SetOwner(new SecurityIdentifier(ExpectedOwnerSid));
            acl.AddAccessRule(SyntheticRule(ExpectedOwnerSid, ownerRights, ownerInheritance, ownerPropagation,
                AccessControlType.Allow));
            if (includeSystem)
                acl.AddAccessRule(SyntheticRule(ExpectedSystemSid, FileSystemRights.FullControl,
                    DirectoryInheritance, PropagationFlags.None, AccessControlType.Allow));
            return acl;
        }
        private static DirectorySecurity ValidDirectoryAcl()
        {
            return SyntheticDirectoryAcl(DirectoryInheritance, PropagationFlags.None, FileSystemRights.FullControl, true);
        }
        private static FileSecurity SyntheticFileAcl(bool inherited)
        {
            SecurityIdentifier owner = new SecurityIdentifier(ExpectedOwnerSid);
            RawAcl discretionary = new RawAcl(2, 2);
            AceFlags flags = inherited ? AceFlags.Inherited : AceFlags.None;
            discretionary.InsertAce(0, new CommonAce(flags, AceQualifier.AccessAllowed,
                (int)FileSystemRights.FullControl, owner, false, null));
            discretionary.InsertAce(1, new CommonAce(flags, AceQualifier.AccessAllowed,
                (int)FileSystemRights.FullControl, new SecurityIdentifier(ExpectedSystemSid), false, null));
            RawSecurityDescriptor descriptor = new RawSecurityDescriptor(ControlFlags.DiscretionaryAclPresent,
                owner, owner, null, discretionary);
            byte[] bytes = new byte[descriptor.BinaryLength];
            descriptor.GetBinaryForm(bytes, 0);
            FileSecurity acl = new FileSecurity();
            acl.SetSecurityDescriptorBinaryForm(bytes);
            return acl;
        }
        private static void MustRejectAcl(Action validate, string code)
        {
            bool rejected = false;
            try { validate(); }
            catch (InvalidOperationException) { rejected = true; }
            True(rejected, code);
        }

        private static void EvidenceDirectoryAcl()
        {
            QueueProgram.RequirePrivateDirectoryAcl(ValidDirectoryAcl());
            DirectorySecurity selfOnly = SyntheticDirectoryAcl(InheritanceFlags.None,
                PropagationFlags.None, FileSystemRights.FullControl, true);
            MustRejectAcl(delegate { QueueProgram.RequirePrivateDirectoryAcl(selfOnly); }, "directory_reject_self_only");
            DirectorySecurity inheritOnly = SyntheticDirectoryAcl(DirectoryInheritance,
                PropagationFlags.InheritOnly, FileSystemRights.FullControl, true);
            MustRejectAcl(delegate { QueueProgram.RequirePrivateDirectoryAcl(inheritOnly); }, "directory_reject_inherit_only");
            DirectorySecurity noPropagate = SyntheticDirectoryAcl(DirectoryInheritance,
                PropagationFlags.NoPropagateInherit, FileSystemRights.FullControl, true);
            MustRejectAcl(delegate { QueueProgram.RequirePrivateDirectoryAcl(noPropagate); }, "directory_reject_no_propagate");
            DirectorySecurity unexpected = ValidDirectoryAcl();
            unexpected.AddAccessRule(SyntheticRule(UnexpectedSid, FileSystemRights.FullControl,
                DirectoryInheritance, PropagationFlags.None, AccessControlType.Allow));
            MustRejectAcl(delegate { QueueProgram.RequirePrivateDirectoryAcl(unexpected); }, "directory_reject_extra_identity");
            DirectorySecurity missingSystem = SyntheticDirectoryAcl(DirectoryInheritance,
                PropagationFlags.None, FileSystemRights.FullControl, false);
            MustRejectAcl(delegate { QueueProgram.RequirePrivateDirectoryAcl(missingSystem); }, "directory_reject_missing_system");
            DirectorySecurity wrongOwner = ValidDirectoryAcl();
            wrongOwner.SetOwner(new SecurityIdentifier(UnexpectedSid));
            MustRejectAcl(delegate { QueueProgram.RequirePrivateDirectoryAcl(wrongOwner); }, "directory_reject_wrong_owner");
            DirectorySecurity deny = ValidDirectoryAcl();
            deny.AddAccessRule(SyntheticRule(ExpectedOwnerSid, FileSystemRights.Read,
                DirectoryInheritance, PropagationFlags.None, AccessControlType.Deny));
            MustRejectAcl(delegate { QueueProgram.RequirePrivateDirectoryAcl(deny); }, "directory_reject_deny");
            DirectorySecurity nonFull = SyntheticDirectoryAcl(DirectoryInheritance,
                PropagationFlags.None, FileSystemRights.ReadAndExecute, true);
            MustRejectAcl(delegate { QueueProgram.RequirePrivateDirectoryAcl(nonFull); }, "directory_reject_nonfull");
            DirectorySecurity unprotected = ValidDirectoryAcl();
            unprotected.SetAccessRuleProtection(false, false);
            MustRejectAcl(delegate { QueueProgram.RequirePrivateDirectoryAcl(unprotected); }, "directory_reject_unprotected");
        }

        private static void EvidenceFileAcl()
        {
            QueueProgram.RequirePrivateFileAcl(SyntheticFileAcl(false));
            QueueProgram.RequirePrivateFileAcl(SyntheticFileAcl(true));
            FileSecurity unexpected = SyntheticFileAcl(false);
            unexpected.AddAccessRule(SyntheticRule(UnexpectedSid, FileSystemRights.FullControl,
                InheritanceFlags.None, PropagationFlags.None, AccessControlType.Allow));
            MustRejectAcl(delegate { QueueProgram.RequirePrivateFileAcl(unexpected); }, "file_reject_extra_identity");
            FileSecurity wrongOwner = SyntheticFileAcl(false);
            wrongOwner.SetOwner(new SecurityIdentifier(UnexpectedSid));
            MustRejectAcl(delegate { QueueProgram.RequirePrivateFileAcl(wrongOwner); }, "file_reject_wrong_owner");
            FileSecurity missingSystem = SyntheticFileAcl(false);
            missingSystem.PurgeAccessRules(new SecurityIdentifier(ExpectedSystemSid));
            MustRejectAcl(delegate { QueueProgram.RequirePrivateFileAcl(missingSystem); }, "file_reject_missing_system");
            FileSecurity deny = SyntheticFileAcl(false);
            deny.AddAccessRule(SyntheticRule(ExpectedOwnerSid, FileSystemRights.Read,
                InheritanceFlags.None, PropagationFlags.None, AccessControlType.Deny));
            MustRejectAcl(delegate { QueueProgram.RequirePrivateFileAcl(deny); }, "file_reject_deny");
            FileSecurity nonFull = SyntheticFileAcl(false);
            nonFull.PurgeAccessRules(new SecurityIdentifier(ExpectedOwnerSid));
            nonFull.AddAccessRule(SyntheticRule(ExpectedOwnerSid, FileSystemRights.ReadAndExecute,
                InheritanceFlags.None, PropagationFlags.None, AccessControlType.Allow));
            MustRejectAcl(delegate { QueueProgram.RequirePrivateFileAcl(nonFull); }, "file_reject_nonfull");
            FileSecurity inheritedRights = SyntheticFileAcl(false);
            inheritedRights.PurgeAccessRules(new SecurityIdentifier(ExpectedOwnerSid));
            bool platformRejectedFileInheritance = false;
            try
            {
                inheritedRights.AddAccessRule(SyntheticRule(ExpectedOwnerSid, FileSystemRights.FullControl,
                    DirectoryInheritance, PropagationFlags.None, AccessControlType.Allow));
            }
            catch (ArgumentException) { platformRejectedFileInheritance = true; }
            if (platformRejectedFileInheritance)
                True(platformRejectedFileInheritance, "file_platform_rejects_unrepresentable_inheritance");
            else
                MustRejectAcl(delegate { QueueProgram.RequirePrivateFileAcl(inheritedRights); }, "file_reject_propagating_flags");
        }
        private static void NativeImportAllowlist()
        {
            HashSet<string> allowed = new HashSet<string>(StringComparer.Ordinal) {
                "GetStdHandle", "GetFileType", "GetConsoleMode", "GetNumberOfConsoleInputEvents", "PeekConsoleInputW"
            };
            HashSet<string> actual = new HashSet<string>(StringComparer.Ordinal);
            foreach (Type type in typeof(Collector).Assembly.GetTypes())
            {
                foreach (MethodInfo method in type.GetMethods(BindingFlags.Public | BindingFlags.NonPublic |
                    BindingFlags.Static | BindingFlags.Instance | BindingFlags.DeclaredOnly))
                {
                    object[] attributes = method.GetCustomAttributes(typeof(DllImportAttribute), false);
                    foreach (object item in attributes)
                    {
                        DllImportAttribute attribute = (DllImportAttribute)item;
                        string entry = String.IsNullOrEmpty(attribute.EntryPoint) ? method.Name : attribute.EntryPoint;
                        True(allowed.Contains(entry), "native_import_allowlist");
                        True(String.Equals("kernel32.dll", attribute.Value, StringComparison.OrdinalIgnoreCase), "native_module");
                        True(actual.Add(entry), "native_import_unique");
                        True(attribute.SetLastError, "native_error_cache");
                    }
                }
            }
            Equal(5, actual.Count, "native_import_count");
        }

        public static int Main()
        {
            Case[] cases = new Case[] {
                new Case("layout_and_offsets", Layout),
                new Case("mixed_event_aggregates", MixedEvents),
                new Case("windows_bool_nonzero", NonzeroBool),
                new Case("empty_first_count", EmptyFirstCount),
                new Case("empty_at_peek_race", QueueEmptiedBeforePeek),
                new Case("concurrent_count_observations", ConcurrentArrivalAndDeparture),
                new Case("fixed_cap_and_prefix_only", FixedCapAndTailIgnored),
                new Case("invalid_standard_handles", InvalidHandles),
                new Case("non_console_standard_handles", NonConsoleTypes),
                new Case("api_false_and_error_capture", BooleanApiFailures),
                new Case("invalid_returned_count", InvalidReturnedCount),
                new Case("api_exception_cleanup", ApiExceptionsAndCleanup),
                new Case("invalid_clock_and_deadline", ClockGates),
                new Case("poisoned_payload_invariance", PoisonedPayloadDoesNotAffectJson),
                new Case("json_output_allowlist", JsonAllowlist),
                new Case("unknown_types_opaque", UnknownTypesStayOpaque),
                new Case("evidence_directory_acl", EvidenceDirectoryAcl),
                new Case("evidence_file_acl", EvidenceFileAcl),
                new Case("native_import_allowlist", NativeImportAllowlist)
            };
            int passed = 0;
            foreach (Case item in cases)
            {
                try
                {
                    item.Body();
                    passed++;
                    Console.WriteLine("QUEUE_OFFLINE_TEST_PASS " + item.Name);
                }
                catch
                {
                    Console.WriteLine("QUEUE_OFFLINE_TEST_FAILED " + item.Name);
                    Console.WriteLine("QUEUE_OFFLINE_SUMMARY Passed=" + passed + "; Total=" + cases.Length + "; NativeQueueCalls=0");
                    return 1;
                }
            }
            Console.WriteLine("QUEUE_OFFLINE_SUMMARY Passed=" + passed + "; Total=" + cases.Length + "; NativeQueueCalls=0");
            return 0;
        }
    }
}
