package io.hsiaopingkuo.stockholdings.dto;

import io.hsiaopingkuo.stockholdings.calc.DividendDetail;
import io.hsiaopingkuo.stockholdings.calc.DividendSource;

/**
 * 網頁明細頁的一次除權息（第 6 題）。現金股利用和 /api/v2 相同的整數元。
 *
 * @param detailMismatch 上市明細和列表的減除股利參考價對不上（交卷後修補）；只影響顯示，不影響數字
 */
public record DividendRow(DividendDetail detail, boolean detailMismatch) {

	/** 「官方（待確認）」：只有採用官方數字的那筆才標，數字照常計入。 */
	public boolean unconfirmed() {
		return detailMismatch && detail.source() == DividendSource.OFFICIAL;
	}

	// 二代健保：單次給付 2 萬元以上，入帳時先扣 2.11% 補充保費
	static final long SUPPLEMENTARY_PREMIUM_THRESHOLD = 20_000L;

	/** 現金股利（整數元）；「無法取得」時是 null。 */
	public Long cash() {
		return ApiHoldingResponse.toWholeYuan(detail.cashDividend());
	}

	public boolean supplementaryPremium() {
		Long cash = cash();
		return cash != null && cash >= SUPPLEMENTARY_PREMIUM_THRESHOLD;
	}

	public String kindLabel() {
		return switch (detail.kind()) {
			case CASH -> "息";
			case STOCK -> "權";
			case CASH_AND_STOCK -> "權息";
		};
	}

	public String sourceLabel() {
		return switch (detail.source()) {
			case OFFICIAL -> unconfirmed() ? "官方（待確認）" : "官方";
			case ESTIMATED -> "估算";
			case UNAVAILABLE -> "無法取得";
		};
	}
}
