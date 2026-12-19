import gzip
import hashlib
import json
import unittest

from strategy_engine.phase14.universe import records
from strategy_engine.phase1415.hardening import UNIVERSE
from strategy_engine.phase1460b.upstox_instruments import (
    CashIdentity,
    bind_frozen_universe,
    bind_instrument,
)

INFY = CashIdentity("INFY", "NSE", "INE009A01021", "INFY")
NSDL = CashIdentity("NSDL BSE", "BSE", "INE301O01023", "NSDL")


def instrument(identity: CashIdentity, token: str = "1594") -> dict[str, object]:
    segment = f"{identity.exchange}_EQ"
    return {
        "exchange": identity.exchange,
        "segment": segment,
        "isin": identity.isin,
        "trading_symbol": identity.trading_symbol,
        "instrument_key": f"{segment}|{identity.isin}",
        "exchange_token": token,
        "instrument_type": "EQ" if identity.exchange == "NSE" else "B",
    }


def document(*rows: dict[str, object]) -> bytes:
    return json.dumps(rows).encode()


class UpstoxInstrumentsTest(unittest.TestCase):
    def test_binds_exact_identity_and_hash_of_gzip_master(self) -> None:
        raw = document(instrument(INFY), instrument(NSDL, "544467"))
        sealed = gzip.compress(raw, mtime=0)
        binding = bind_instrument(INFY, sealed)
        self.assertEqual(binding.identity, INFY)
        self.assertEqual(binding.instrument_key, "NSE_EQ|INE009A01021")
        self.assertEqual(binding.exchange_token, "1594")
        self.assertEqual(binding.master_sha256, hashlib.sha256(sealed).hexdigest())
        self.assertEqual(bind_instrument(INFY, raw).master_sha256, hashlib.sha256(raw).hexdigest())

    def test_bse_nsdl_requires_an_explicit_bse_identity(self) -> None:
        master = document(instrument(NSDL, "544467"))
        binding = bind_instrument(NSDL, master)
        self.assertEqual(binding.identity.label, "NSDL BSE")
        self.assertEqual(binding.identity.trading_symbol, "NSDL")
        self.assertEqual(binding.instrument_key, "BSE_EQ|INE301O01023")
        self.assertEqual(binding.exchange_token, "544467")
        frozen = CashIdentity("NSDL BSE", "NSE", NSDL.isin, "NSDL BSE")
        with self.assertRaisesRegex(ValueError, "^UPSTOX_INSTRUMENT_NOT_FOUND$"):
            bind_instrument(frozen, master)

    def test_wrong_scope_and_unsupported_security_fail_closed(self) -> None:
        for changes in (
            {"exchange": "BSE"},
            {"segment": "NSE_FO"},
            {"isin": "INE002A01018"},
            {"trading_symbol": "INFY-EQ"},
            {"instrument_type": "BE"},
            {"security_type": "ETF"},
            {"security_type": None},
        ):
            with self.subTest(changes=changes):
                with self.assertRaisesRegex(ValueError, "^UPSTOX_CASH_IDENTITY_MISMATCH$"):
                    bind_instrument(INFY, document(instrument(INFY) | changes))

    def test_duplicate_key_symbol_isin_or_exchange_token_is_ambiguous(self) -> None:
        original = instrument(INFY)
        another = instrument(CashIdentity("TCS", "NSE", "INE467B01029", "TCS"), "11536")
        for duplicate in (
            original,
            another | {"trading_symbol": "INFY"},
            another | {"isin": INFY.isin},
            another | {"exchange_token": "1594"},
        ):
            with self.subTest(duplicate=duplicate):
                with self.assertRaisesRegex(ValueError, "^UPSTOX_AMBIGUOUS_INSTRUMENT$"):
                    bind_instrument(INFY, document(original, duplicate))

    def test_invalid_path_keys_and_exchange_tokens_are_rejected(self) -> None:
        for token in ("", "0", "01594", 1594, "1594/", "1594%2F", "4294967296"):
            with self.subTest(token=token):
                with self.assertRaisesRegex(ValueError, "^UPSTOX_INVALID_EXCHANGE_TOKEN$"):
                    bind_instrument(INFY, document(instrument(INFY) | {"exchange_token": token}))
        with self.assertRaisesRegex(ValueError, "^UPSTOX_INSTRUMENT_NOT_FOUND$"):
            bind_instrument(
                INFY, document(instrument(INFY) | {"instrument_key": "NSE_EQ%7CINE009A01021"})
            )
        with self.assertRaisesRegex(ValueError, "^UPSTOX_INVALID_CASH_IDENTITY$"):
            CashIdentity("INFY", "NSE", "INE009A0102/", "INFY")

    def test_malformed_json_gzip_and_duplicate_properties_fail_closed(self) -> None:
        for malformed in (b"[]", b"{}", b"[null]", b"\x1f\x8b", b"\xffbad", b"[{}"):
            with self.subTest(malformed=malformed):
                with self.assertRaisesRegex(ValueError, "^UPSTOX_MASTER_"):
                    bind_instrument(INFY, malformed)
        with self.assertRaisesRegex(ValueError, "^UPSTOX_MASTER_DUPLICATE_FIELD$"):
            bind_instrument(INFY, b'[{"exchange":"NSE","exchange":"BSE"}]')
        with self.assertRaisesRegex(ValueError, "^UPSTOX_MASTER_INVALID_NUMBER$"):
            bind_instrument(INFY, b'[{"tick_size":NaN}]')

    def test_full_synthetic_mapping_preserves_all_labels_and_original_order(self) -> None:
        identities = frozen_identities()
        master = document(
            *(instrument(identity, str(index)) for index, identity in enumerate(identities, 1))
        )
        bindings = bind_frozen_universe(reversed(identities), master)
        self.assertEqual(len(bindings), 1_115)
        self.assertEqual(tuple(binding.identity for binding in bindings), identities)
        self.assertEqual(len({binding.instrument_key for binding in bindings}), 1_115)
        self.assertEqual(
            {binding.master_sha256 for binding in bindings}, {hashlib.sha256(master).hexdigest()}
        )

    def test_frozen_mapping_rejects_missing_duplicate_extra_or_substituted_members(self) -> None:
        identities = frozen_identities()
        # Validate the identity set before opening even a malformed master.
        with self.assertRaisesRegex(ValueError, "^UPSTOX_FROZEN_LABELS_REQUIRED$"):
            bind_frozen_universe(identities[:-1], b"invalid")
        with self.assertRaisesRegex(ValueError, "^UPSTOX_DUPLICATE_FROZEN_LABEL$"):
            bind_frozen_universe((*identities, identities[0]), b"invalid")
        extra = CashIdentity("UNFROZEN", "NSE", INFY.isin, INFY.trading_symbol)
        with self.assertRaisesRegex(ValueError, "^UPSTOX_FROZEN_LABELS_REQUIRED$"):
            bind_frozen_universe((*identities[:-1], extra), b"invalid")
        with self.assertRaisesRegex(ValueError, "^UPSTOX_FROZEN_IDENTITY_MISMATCH:NSDL BSE$"):
            bind_frozen_universe(
                (NSDL if identity.label == NSDL.label else identity for identity in identities),
                b"invalid",
            )
        alias = CashIdentity("INFY", "NSE", INFY.isin, "INFY-EQ")
        with self.assertRaisesRegex(ValueError, "^UPSTOX_FROZEN_IDENTITY_MISMATCH:INFY$"):
            bind_frozen_universe(
                (alias if identity.label == alias.label else identity for identity in identities),
                b"invalid",
            )


def frozen_identities() -> tuple[CashIdentity, ...]:
    return tuple(
        CashIdentity(row["symbol"], row["exchange"], f"INE{index:09d}", row["symbol"])
        for index, row in enumerate(records(UNIVERSE), 1)
    )
