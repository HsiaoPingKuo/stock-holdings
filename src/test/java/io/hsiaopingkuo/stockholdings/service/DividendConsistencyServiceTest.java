package io.hsiaopingkuo.stockholdings.service;

import static io.hsiaopingkuo.stockholdings.service.DividendTestSupport.esunDetail;
import static io.hsiaopingkuo.stockholdings.service.DividendTestSupport.rowOf;
import static io.hsiaopingkuo.stockholdings.service.DividendTestSupport.tpexRows2025;
import static io.hsiaopingkuo.stockholdings.service.DividendTestSupport.twseRows2025;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.hsiaopingkuo.stockholdings.entity.DividendEvent;
import io.hsiaopingkuo.stockholdings.entity.Market;
import io.hsiaopingkuo.stockholdings.quote.DividendDetailResult;
import io.hsiaopingkuo.stockholdings.quote.TwseDividendDetail;
import io.hsiaopingkuo.stockholdings.repository.DividendEventRepository;
import io.hsiaopingkuo.stockholdings.repository.DividendFetchRangeRepository;

/**
 * 明細頁「官方（待確認）」用的查詢（交卷後修補）：只用已經存的欄位重新比對，只挑出上市、查到明細、對不上的。
 * 列表用實測的 2025-06～07 上市、上櫃列表。
 */
@DataJpaTest
@Import({ DividendConsistencyService.class, DividendEventWriter.class })
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DividendConsistencyServiceTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 15, 0);
	private static final LocalDate ESUN_EX_DATE = LocalDate.of(2025, 7, 22);

	@Autowired
	private DividendConsistencyService service;

	@Autowired
	private DividendEventWriter writer;

	@Autowired
	private DividendEventRepository eventRepository;

	@Autowired
	private DividendFetchRangeRepository rangeRepository;

	@BeforeEach
	void 存入實測列表() {
		清空資料();
		writer.saveListYear(Market.TWSE, 2025, twseRows2025(), true, NOW);
		writer.saveListYear(Market.TPEX, 2025, tpexRows2025(), true, NOW);
	}

	@AfterEach
	void 清空資料() {
		eventRepository.deleteAllInBatch();
		rangeRepository.deleteAllInBatch();
	}

	private Long eventId(Market market, String code) {
		return eventRepository.findAll().stream()
				.filter(event -> event.getMarket() == market && event.getCode().equals(code))
				.map(DividendEvent::getId)
				.findFirst()
				.orElseThrow();
	}

	@Test
	void 明細一致_沒有待確認() {
		writer.saveDetailResult(eventId(Market.TWSE, "2884"), esunDetail(), NOW);

		assertThat(service.unconfirmedExDates("2884")).isEmpty();
	}

	@Test
	void 明細對不上_那一天是待確認() {
		// 現金股利讀錯成 0.5 元：反推 (34.20 − 0.5) ÷ 1.01 = 33.366，比列表 32.67 多 0.696
		writer.saveDetailResult(eventId(Market.TWSE, "2884"),
				DividendDetailResult.found(new TwseDividendDetail("2884", new BigDecimal("0.5"), BigDecimal.TEN)), NOW);

		assertThat(service.unconfirmedExDates("2884")).containsExactly(ESUN_EX_DATE);
	}

	@Test
	void 明細還沒查_或查不到_不算待確認() {
		assertThat(service.unconfirmedExDates("2884")).isEmpty();

		writer.saveDetailResult(eventId(Market.TWSE, "2884"), DividendDetailResult.notFound(), NOW);

		assertThat(service.unconfirmedExDates("2884")).isEmpty();
	}

	@Test
	void 上櫃沒有明細_不比對() {
		String code = rowOf(tpexRows2025(), "8069").code();

		assertThat(service.unconfirmedExDates(code)).isEmpty();
	}
}
