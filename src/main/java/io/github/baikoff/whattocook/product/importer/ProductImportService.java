package io.github.baikoff.whattocook.product.importer;

import io.github.baikoff.whattocook.product.domain.ImportedProduct;
import io.github.baikoff.whattocook.product.domain.ProductImportConflictException;
import io.github.baikoff.whattocook.product.repository.ProductImportRepository;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductImportService {
	private static final long MAX_BYTES = 512L * 1024 * 1024;
	private static final int BATCH_SIZE = 250;
	private final ProductImportRepository repository;
	private final UsdaSrLegacyReader reader;
	public ProductImportService(ProductImportRepository repository, UsdaSrLegacyReader reader) {
		this.repository = repository; this.reader = reader;
	}

	@Transactional(timeout = 600)
	public ImportResult importFile(String location, String format, String version) {
		if (!"USDA_SR_LEGACY_JSON".equals(format) || version == null || !version.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")) {
			throw new IllegalArgumentException("Укажи формат USDA_SR_LEGACY_JSON и новую версию источника до 100 символов");
		}
		var path = localPath(location);
		try {
			if (!Files.isRegularFile(path) || !Files.isReadable(path) || Files.size(path) == 0 || Files.size(path) > MAX_BYTES) {
				throw new IllegalArgumentException("Нужен читаемый локальный JSON-файл размером до 512 МБ");
			}
			repository.lockImports();
			var digest = UsdaSrLegacyReader.sha256();
			var batch = new ArrayList<ImportedProduct>(BATCH_SIZE);
			int count;
			try (var input = new DigestInputStream(new LimitedInputStream(Files.newInputStream(path)), digest)) {
				count = reader.read(input, product -> {
					batch.add(product);
					if (batch.size() == BATCH_SIZE) { repository.saveBatch(version, List.copyOf(batch)); batch.clear(); }
				});
			}
			if (!batch.isEmpty()) repository.saveBatch(version, List.copyOf(batch));
			var hash = HexFormat.of().formatHex(digest.digest());
			boolean repeated = repository.complete(version, hash, count);
			return new ImportResult(count, hash, repeated);
		} catch (ProductImportConflictException exception) {
			throw new IllegalArgumentException(exception.getMessage(), exception);
		} catch (IOException exception) {
			throw new IllegalArgumentException("Не удалось прочитать локальный файл импорта", exception);
		}
	}

	private Path localPath(String location) {
		if (location == null) throw new IllegalArgumentException("Не указан локальный файл импорта");
		var uri = URI.create(location);
		if (!"file".equalsIgnoreCase(uri.getScheme()) || (uri.getAuthority() != null && !uri.getAuthority().isEmpty())
				|| uri.getQuery() != null || uri.getFragment() != null) {
			throw new IllegalArgumentException("Импорт принимает только локальный file: URI, не HTTP, ZIP или сетевой путь");
		}
		return uri.isOpaque() ? Path.of(uri.getSchemeSpecificPart()) : Path.of(uri);
	}
	public record ImportResult(int recordCount, String fileHash, boolean repeated) {}

	private static final class LimitedInputStream extends FilterInputStream {
		private long bytes;
		LimitedInputStream(InputStream input) { super(input); }
		@Override public int read() throws IOException {
			int value = in.read(); if (value >= 0) requireLimit(1); return value;
		}
		@Override public int read(byte[] buffer, int offset, int length) throws IOException {
			int read = in.read(buffer, offset, length); if (read > 0) requireLimit(read); return read;
		}
		private void requireLimit(int read) throws IOException {
			if ((bytes += read) > MAX_BYTES) throw new IOException("Превышен размер файла импорта");
		}
	}
}
