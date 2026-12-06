package io.hsiaopingkuo.stockholdings.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.hsiaopingkuo.stockholdings.entity.DividendEvent;
import io.hsiaopingkuo.stockholdings.repository.DividendEventRepository;

/**
 * 網頁明細頁用：哪些除權息的明細和列表參考價對不上，要標「官方（待確認）」（交卷後修補）。
 *
 * 每次打開頁面都用 dividend_event 已經存的欄位重新比對：不新增欄位，比對規則改了也不必回頭更新舊資料。
 * 只給網頁用，API 不提供這個標記（要改 API 欄位）。
 * 不沿用 HoldingV2View 裡的事件：那裡已經轉成重播用的 DividendEventInput，沒有前收、參考價、明細的原始值。
 * 只讀資料庫、不寫 log：對不上的 WARN 只在寫入明細時（DividendEventWriter）記一次。
 */
@Service
@Transactional(readOnly = true)
public class DividendConsistencyService {

	private final DividendEventRepository eventRepository;

	public DividendConsistencyService(DividendEventRepository eventRepository) {
		this.eventRepository = eventRepository;
	}

	/** 這個代號裡，明細和參考價對不上的除權息日。 */
	public Set<LocalDate> unconfirmedExDates(String code) {
		return eventRepository.findByCodeInOrderByCodeAscExDateAscIdAsc(List.of(code)).stream()
				.filter(event -> event.checkDetail().mismatch())
				.map(DividendEvent::getExDate)
				.collect(Collectors.toSet());
	}
}
