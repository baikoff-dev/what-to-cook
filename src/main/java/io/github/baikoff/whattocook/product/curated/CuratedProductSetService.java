package io.github.baikoff.whattocook.product.curated;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CuratedProductSetService {
	private final CuratedProductSetReader reader;
	private final CuratedProductSetRepository repository;
	public CuratedProductSetService(CuratedProductSetReader reader, CuratedProductSetRepository repository) {
		this.reader = reader; this.repository = repository;
	}
	@Transactional(timeout = 60)
	public CuratedProductSetRepository.Result apply(String location) { return repository.apply(reader.read(location)); }
}
