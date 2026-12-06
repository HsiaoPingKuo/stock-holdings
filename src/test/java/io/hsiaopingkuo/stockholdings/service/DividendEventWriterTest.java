package io.hsiaopingkuo.stockholdings.service;

import static io.hsiaopingkuo.stockholdings.service.DividendTestSupport.esunDetail;
import static io.hsiaopingkuo.stockholdings.service.DividendTestSupport.twseRows2025;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.hsiaopingkuo.stockholdings.calc.DividendSource;
import io.hsiaopingkuo.stockholdings.entity.DividendDetailStatus;
import io.hsiaopingkuo.stockholdings.entity.DividendEvent;
import io.hsiaopingkuo.stockholdings.entity.Market;
import io.hsiaopingkuo.stockholdings.quote.DividendDetailResult;
import io.hsiaopingkuo.stockholdings.quote.TwseDividendDetail;
import io.hsiaopingkuo.stockholdings.repository.DividendEventRepository;
import io.hsiaopingkuo.stockholdings.repository.DividendFetchRangeRepository;

/**
 * 寫入明細時的比對 log（交卷後修補）：對不上記一筆 WARN、照常存；一致、查不到都不記。
 * 列表用實測的 2025-06～07 上市列表（2884 玉山金 2025-07-22：前收 34.20、減除股利參考價 32.67）。
 * log 用 Logback 的 ListAppender 接住，不依賴 Spring Boot 的測試工具。
 */
@DataJpaTest
@Import(DividendEventWriter.class)
// 寫入用 DividendEventWriter 自己的交易，要真的 commit；資料由「清空資料」負責清掉
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DividendEventWriterTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 15, 0);
	private static final LocalDate ESUN_EX_DATE = LocalDate.of(2025, 7, 22);

	@Autowired
	private DividendEventWriter writer;

	@Autowired
	private DividendEventRepository eventRepository;

	@Autowired
	private DividendFetchRangeRepository rangeRepository;

	private final Logger writerLog = (Logger) LoggerFactory.getLogger(DividendEventWriter.class);
	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

	@BeforeEach
	void 接住log並存入實測列表() {
		eventRepository.deleteAllInBatch();
		rangeRepository.deleteAllInBatch();
		writer.saveListYear(Market.TWSE, 2025, twseRows2025(), true, NOW);
		logs.start();
		writerLog.addAppender(logs);
	}

	@AfterEach
	void 清空資料() {
		writerLog.detachAppender(logs);
		eventRepository.deleteAllInBatch();
		rangeRepository.deleteAllInBatch();
	}

	private DividendEvent esun() {
		return eventRepository.findAll().stream()
				.filter(event -> event.getCode().equals("2884") && event.getExDate().equals(ESUN_EX_DATE))
				.findFirst()
				.orElseThrow();
	}

	private List<String> warnings() {
		return logs.list.stream()
				.filter(event -> event.getLevel() == Level.WARN)
				.map(ILoggingEvent::getFormattedMessage)
				.toList();
	}

	@Test
	void 明細和參考價一致_不記log() {
		// 實測明細：現金 1.2 元、每千股 10 股 → 反推 32.6733，列表 32.67
		DividendDetailStatus saved = writer.saveDetailResult(esun().getId(), esunDetail(), NOW);

		assertThat(saved).isEqualTo(DividendDetailStatus.FOUND);
		assertThat(warnings()).isEmpty();
	}

	@Test
	void 配股單位差1000倍_記一筆WARN_數字照常存_不自動修正() {
		DividendDetailResult wrongUnit = DividendDetailResult
				.found(new TwseDividendDetail("2884", new BigDecimal("1.2"), new BigDecimal("10000")));

		DividendDetailStatus saved = writer.saveDetailResult(esun().getId(), wrongUnit, NOW);

		assertThat(saved).isEqualTo(DividendDetailStatus.FOUND);
		// (34.20 − 1.2) ÷ 11 = 3，差距 3 − 32.67 = −29.67
		assertThat(warnings()).singleElement().satisfies(message -> assertThat(message)
				.contains("2884", "2025-07-22", "C=1.2", "S=10000", "反推參考價 3，", "列表 32.67", "差距 -29.67"));
		// 只標記：採用的數字、來源都照明細存
		DividendEvent esun = esun();
		assertThat(esun.getSource()).isEqualTo(DividendSource.OFFICIAL);
		assertThat(esun.getStockPerThousand()).isEqualByComparingTo("10000");
		assertThat(esun.checkDetail().mismatch()).isTrue();
	}

	@Test
	void 查不到明細_不比對也不記log() {
		writer.saveDetailResult(esun().getId(), DividendDetailResult.notFound(), NOW);

		assertThat(warnings()).isEmpty();
	}
}
