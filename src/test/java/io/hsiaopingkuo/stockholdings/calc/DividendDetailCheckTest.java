package io.hsiaopingkuo.stockholdings.calc;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.hsiaopingkuo.stockholdings.calc.DividendDetailCheck.Comparison;
import io.hsiaopingkuo.stockholdings.calc.DividendDetailCheck.Result;

/**
 * 明細和減除股利參考價的比對（交卷後修補）。
 * 真實資料：明細的 C、S 來自 src/test/resources/dividends/twse-twt49u-detail-*.json（解析結果在 TwseDividendDetailClientTest 驗證），
 * 前收、減除股利參考價來自官方上市列表 TWT49U（2026-12-06 從本機資料庫讀出，數字照官方原值）。
 */
class DividendDetailCheckTest {

	private static Comparison compare(String prevClose, String listed, String cash, String stock) {
		return DividendDetailCheck.compare(decimal(prevClose), decimal(listed), decimal(cash), decimal(stock), false);
	}

	private static BigDecimal decimal(String value) {
		return value == null ? null : new BigDecimal(value);
	}

	// ===== 真實資料：12 筆都要一致 =====

	@ParameterizedTest(name = "{0} {1}")
	@CsvSource({
			// 代號, 除權息日, 前收, 減除股利參考價, C, S, 預期差距（反推 − 列表，6 位小數）
			"2884, 2025-07-22, 34.20, 32.67, 1.2, 10, 0.003267",
			// 只除息：1060.49998 無條件捨去是 1060.49，差距 +0.00998 接近上限 0.01，四捨五入會判錯
			"2330, 2025-06-12, 1065.00, 1060.49, 4.50002, 0, 0.009980",
			"1519, 2024-07-25, 940.00, 849.09, 6, 100, 0.000909",
			"1808, 2024-09-26, 119.50, 52.95, 3, 1200, 0.004545",
			"3056, 2023-08-18, 48.00, 31.13, 4.1, 410, 0.004752",
			"2597, 2024-08-14, 202.00, 144.28, 0, 400, 0.005714",
			// 明細 S 顯示 109.3，官方實際約 109.278：差距是負的，靠 ε 涵蓋
			"6446, 2026-07-09, 1530.00, 1377.93, 1.490152, 109.3, -0.025152",
			// 股價最高、配股最多
			"6669, 2026-09-02, 7800.00, 2614.99, 0, 1982.8, 0.002624",
			// 有現金增資，明細 S 顯示 200.1：差距是負的，靠 ε 涵蓋
			"7610, 2026-07-13, 2650.00, 2207.80, 0.5, 200.1, -0.067311",
			// 有現金增資：減除股利參考價不受增資影響
			"2614, 2026-10-06, 19.10, 17.31, 0.4, 80, 0.004815",
			"6191, 2025-07-18, 91.90, 88.88, 3.010103, 0, 0.009897",
			// 只有現金增資、沒有配股：減除股利參考價 = 前收
			"3311, 2025-06-19, 38.00, 38.00, 0, 0, 0.000000"
	})
	void 真實資料_12筆都一致(String code, String exDate, String prevClose, String listed, String cash, String stock,
			String expectedDifference) {
		Comparison comparison = compare(prevClose, listed, cash, stock);

		assertThat(comparison.result()).isEqualTo(Result.CONSISTENT);
		assertThat(comparison.mismatch()).isFalse();
		assertThat(comparison.listedReference()).isEqualByComparingTo(listed);
		assertThat(comparison.difference().setScale(6, java.math.RoundingMode.HALF_UP))
				.isEqualByComparingTo(expectedDifference);
	}

	@Test
	void 反推值和容許範圍_2884() {
		Comparison comparison = compare("34.20", "32.67", "1.2", "10");

		// (34.20 − 1.2) ÷ 1.01 = 32.6732673267...
		assertThat(comparison.derivedReference()).isEqualByComparingTo("32.6732673267");
		// ε = 0.01 + 32.67 × 0.0001 ÷ 1.01 = 0.0132346535
		assertThat(comparison.tolerance()).isEqualByComparingTo("0.0132346535");
		assertThat(comparison.lowerBound()).isEqualByComparingTo("-0.0132346535");
		assertThat(comparison.upperBound()).isEqualByComparingTo("0.0232346535");
	}

	@Test
	void 容許範圍隨配股率縮小_6669配股最多_比6446小() {
		// 6669：0.01 + 2614.99 × 0.0001 ÷ 2.9828 ≈ 0.0977；6446：0.01 + 1377.93 × 0.0001 ÷ 1.1093 ≈ 0.1342
		assertThat(compare("7800.00", "2614.99", "0", "1982.8").tolerance())
				.isBetween(new BigDecimal("0.0976"), new BigDecimal("0.0978"));
		assertThat(compare("1530.00", "1377.93", "1.490152", "109.3").tolerance())
				.isBetween(new BigDecimal("0.1341"), new BigDecimal("0.1343"));
	}

	// ===== 邊界：列表值 100、S = 0 → ε = 0.01 + 0.01 = 0.02，一致的範圍是 −0.02 ≤ 差距 < 0.03 =====

	@Test
	void 邊界_差距剛好負ε_一致() {
		assertThat(compare("100.00", "100.00", "0.02", "0").result()).isEqualTo(Result.CONSISTENT);
	}

	@Test
	void 邊界_差距比負ε再小一點_對不上() {
		assertThat(compare("100.00", "100.00", "0.0200000001", "0").result()).isEqualTo(Result.MISMATCH);
	}

	@Test
	void 邊界_差距比上限小一點_一致() {
		assertThat(compare("100.03", "100.00", "0.0000000001", "0").result()).isEqualTo(Result.CONSISTENT);
	}

	@Test
	void 邊界_差距剛好等於上限_對不上() {
		// 上限不含等號：無條件捨去後的值不可能剛好差 0.01 ＋ ε
		assertThat(compare("100.03", "100.00", "0", "0").result()).isEqualTo(Result.MISMATCH);
	}

	// ===== 解析錯誤要抓得到 =====

	@Test
	void 配股單位差1000倍_對不上() {
		// 2884 每千股 10 股：誤當成每股 10 股（× 1000）或每百萬股（÷ 1000）
		Comparison perShare = compare("34.20", "32.67", "1.2", "10000");
		Comparison perMillion = compare("34.20", "32.67", "1.2", "0.01");

		assertThat(perShare.result()).isEqualTo(Result.MISMATCH);
		// (34.20 − 1.2) ÷ 11 = 3.0，差 −29.67
		assertThat(perShare.difference()).isEqualByComparingTo("-29.67");
		assertThat(perMillion.result()).isEqualTo(Result.MISMATCH);
	}

	@Test
	void 現金股利欄位對錯_讀成0_對不上() {
		// 2884 真實 C = 1.2
		assertThat(compare("34.20", "32.67", "0", "10").result()).isEqualTo(Result.MISMATCH);
		// 6446 高價：差距 −0.025 → +1.318，超過上限 0.144
		assertThat(compare("1530.00", "1377.93", "0", "109.3").result()).isEqualTo(Result.MISMATCH);
		// 7610 高價、真實 C 只有 0.5：差距 −0.067 → +0.350，超過上限 0.204
		assertThat(compare("2650.00", "2207.80", "0", "200.1").result()).isEqualTo(Result.MISMATCH);
	}

	@Test
	void 現金股利欄位對錯_讀成每股認購金額_對不上() {
		// 7610 的「每股認購金額」是 1,400 元
		assertThat(compare("2650.00", "2207.80", "1400", "200.1").result()).isEqualTo(Result.MISMATCH);
	}

	// ===== 無法比對：不算對不上 =====

	@ParameterizedTest(name = "缺 {0}")
	@CsvSource(nullValues = "null", value = {
			"前收, null, 32.67, 1.2, 10",
			"列表值, 34.20, null, 1.2, 10",
			"C, 34.20, 32.67, null, 10",
			"S, 34.20, 32.67, 1.2, null"
	})
	void 缺任何一個值_無法比對(String missing, String prevClose, String listed, String cash, String stock) {
		Comparison comparison = compare(prevClose, listed, cash, stock);

		assertThat(comparison.result()).isEqualTo(Result.NOT_COMPARABLE);
		assertThat(comparison.mismatch()).isFalse();
		assertThat(comparison.difference()).isNull();
		assertThat(comparison.lowerBound()).isNull();
		assertThat(comparison.upperBound()).isNull();
	}

	@Test
	void ambiguous_無法比對() {
		Comparison comparison = DividendDetailCheck.compare(new BigDecimal("34.20"), new BigDecimal("32.67"),
				new BigDecimal("1.2"), new BigDecimal("10"), true);

		assertThat(comparison.result()).isEqualTo(Result.NOT_COMPARABLE);
	}

	@Test
	void 配股率小於等於負百分之百_資料矛盾_無法比對() {
		assertThat(compare("34.20", "32.67", "1.2", "-1000").result()).isEqualTo(Result.NOT_COMPARABLE);
	}
}
