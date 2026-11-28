# Disposable PostgreSQL execution result

The approved run on port 55437 ended with one Failsafe suite-setup error. The
native startup and JDBC read succeeded. Zero of the ten integration test bodies
ran. No fixture database was created and none of V1–V13 was applied.

The owner approved one run of `PHASE-14.60H-NATIVE-PAPER-DB-01` against
seal `042702782DFBC86D7659A4AEA550E424714A5038BE9CBFECF4E501A0354CE5BB`.
The packet initialized PostgreSQL 18.6, recorded fresh system identifier
`7713234374787290260`, and verified the server process and loopback listener.
In the H suite's `approvedSource("postgres")`, the JDBC identity query returned.
The next line required the test-support class `NativePaperDatabaseIdentityH$Expected`.
Failsafe could not load it. The method exited before validating the returned
identity map and before `CREATE DATABASE`. The private XML contains one suite
error with `NoClassDefFoundError` caused by `ClassNotFoundException`.

The packet performed its one verified fast shutdown. Independent control data
showed the same system identifier, state `shut down` and checksum version 1.
There was no 55437 listener, postmaster PID file or temporary password file.
Both protected snapshot files had SHA-256
`5CAD406424958A41075C11BD8F6ADC337804584BF9820842A40F2A05F6993B92`.
The private data directory, XML, logs and outcome remain under
`%LOCALAPPDATA%\KitePaperIntegration-14.60h-01`.

This execution consumed the disposable approval. Keep the evidence and original
packet intact. Any future database execution needs a fresh isolated target and
its own execution binding. The separately approved manual connectivity attempt
on port 55434 was held during this run.

An offline Failsafe regression reproduced the missing class in the same
non-forked JVM. Adding Maven's test output directory to the integration runtime
classpath made the same regression pass (one test, zero errors). Failsafe still
discovers tests only in the integration output directory. All 35 integration
sources compiled, including this regression. The correction has not been run
against PostgreSQL.
