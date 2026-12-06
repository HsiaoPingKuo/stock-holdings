package io.hsiaopingkuo.stockholdings.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 上市除權息「明細」和列表「減除股利參考價」的一致性比對（交卷後修補）。
 * 純計算：不連網、不碰資料庫。只用來標記「待確認」，不改採用的數字：對不上時分不出是明細錯還是列表錯。
 *
 * 公式（證交所《股票除權除息參考價計算說明》）：
 * 減除股利參考價 ＝（除權息前收盤價 − 每股現金股利 C）÷（1 ＋ 每千股無償配股 S ÷ 1000）
 * 現金增資不影響減除股利參考價，所以有現金增資的事件也能比。
 *
 * 判斷一致：−ε ≤ 差距 < 0.01 ＋ ε，差距 ＝ 反推值（不捨入）− 列表值。
 * - 列表值是官方無條件捨去到 2 位小數（實測 4,867 筆全部符合），所以數字完全相同時差距落在 [0, 0.01)，
 *   上下不對稱；用四捨五入或「上下 0.005」比，會把 2330（差距 +0.00998）這種正常資料判成對不上。
 * - ε ＝ 0.01 ＋ 列表值 × 0.0001 ÷ (1 ＋ S/1000)：
 *   明細的 S 只顯示到小數 1 位（四捨五入），最多差 0.05‰，配股率 (1 ＋ S/1000) 最多差 0.00005，
 *   參考價的相對誤差最多 0.00005 ÷ (1 ＋ S/1000)；取 2 倍當安全係數得到 0.0001。
 *   實測 6446（−0.025）、7610（−0.067）就是這個原因，都在範圍內。
 *   前面的 0.01 是多留一個列表單位，涵蓋 C 只顯示到 6 位小數等其他微小的捨入。
 * - 限制：高價、高配股時 ε 較大，每股約 0.6 元以下的現金股利錯誤不保證抓得到；
 *   配股單位差 1000 倍、欄位整個對錯這類解析錯誤，差距都在數十元以上，一定抓得到。
 */
public final class DividendDetailCheck {

	private static final BigDecimal LIST_UNIT = new BigDecimal("0.01");
	/** 明細 S 的顯示誤差 0.05‰ ＝ 配股率最多差 0.00005，取 2 倍。 */
	private static final BigDecimal RELATIVE_MARGIN = new BigDecimal("0.0001");
	/** 反推值算到 10 位小數再比：只是避免除不盡，不是官方的捨入，比 2 位小數的列表精細很多。 */
	private static final int SCALE = 10;

	private DividendDetailCheck() {
	}

	public enum Result {
		/** 明細和列表一致。 */
		CONSISTENT,
		/** 對不上：明細或列表其中一個可能有誤，標成「待確認」。 */
		MISMATCH,
		/** 缺值、資料互相矛盾、或事件本身是 ambiguous：不算對不上，也不顯示待確認。 */
		NOT_COMPARABLE
	}

	/**
	 * 一次比對的結果。無法比對時，數字欄位都是 null。
	 *
	 * @param derivedReference 用明細反推的減除股利參考價（10 位小數，不捨入成 2 位）
	 * @param listedReference  列表的減除股利參考價
	 * @param difference       反推值 − 列表值
	 * @param tolerance        這一筆的 ε
	 */
	public record Comparison(Result result, BigDecimal derivedReference, BigDecimal listedReference,
			BigDecimal difference, BigDecimal tolerance) {

		public static Comparison notComparable() {
			return new Comparison(Result.NOT_COMPARABLE, null, null, null, null);
		}

		public boolean mismatch() {
			return result == Result.MISMATCH;
		}

		/** 差距的下限 −ε（含）；無法比對時是 null。 */
		public BigDecimal lowerBound() {
			return tolerance == null ? null : DividendDetailCheck.lowerBound(tolerance);
		}

		/** 差距的上限 0.01 ＋ ε（不含）；無法比對時是 null。 */
		public BigDecimal upperBound() {
			return tolerance == null ? null : DividendDetailCheck.upperBound(tolerance);
		}
	}

	/**
	 * @param prevClose               列表的除權息前收盤價
	 * @param listedDividendReference 列表的減除股利參考價
	 * @param cashPerShare            明細的每股現金股利 C
	 * @param stockPerThousand        明細的每千股無償配股 S
	 * @param ambiguous               同一份列表裡這一檔這一天不只一列，不知道該跟哪一列比
	 */
	public static Comparison compare(BigDecimal prevClose, BigDecimal listedDividendReference,
			BigDecimal cashPerShare, BigDecimal stockPerThousand, boolean ambiguous) {
		if (ambiguous || prevClose == null || listedDividendReference == null || cashPerShare == null
				|| stockPerThousand == null) {
			return Comparison.notComparable();
		}
		// S ÷ 1000 用 movePointLeft，小數點移位不會有捨入
		BigDecimal stockRatio = BigDecimal.ONE.add(stockPerThousand.movePointLeft(3));
		if (stockRatio.signum() <= 0) {
			// 配股率小於等於 −100%：資料本身矛盾，公式沒有意義
			return Comparison.notComparable();
		}
		BigDecimal derived = prevClose.subtract(cashPerShare).divide(stockRatio, SCALE, RoundingMode.HALF_UP);
		BigDecimal difference = derived.subtract(listedDividendReference);
		BigDecimal tolerance = LIST_UNIT.add(
				listedDividendReference.multiply(RELATIVE_MARGIN).divide(stockRatio, SCALE, RoundingMode.HALF_UP));
		boolean consistent = difference.compareTo(lowerBound(tolerance)) >= 0
				&& difference.compareTo(upperBound(tolerance)) < 0;
		return new Comparison(consistent ? Result.CONSISTENT : Result.MISMATCH, derived, listedDividendReference,
				difference, tolerance);
	}

	/** 差距的下限 −ε（含）。 */
	private static BigDecimal lowerBound(BigDecimal tolerance) {
		return tolerance.negate();
	}

	/** 差距的上限 0.01 ＋ ε（不含）：數字完全相同時差距最大接近 0.01（無條件捨去），再加上 ε。 */
	private static BigDecimal upperBound(BigDecimal tolerance) {
		return LIST_UNIT.add(tolerance);
	}
}
