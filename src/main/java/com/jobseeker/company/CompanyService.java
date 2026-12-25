package com.jobseeker.company;

import com.jobseeker.common.DocumentText;
import com.jobseeker.common.Texts;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.company.Company.Origin;
import com.jobseeker.config.AgentProperties;
import com.jobseeker.job.BoardClient;
import com.jobseeker.job.BoardProvider;
import com.jobseeker.job.BoardProvider.Board;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.Yaml;

@Service
public class CompanyService {
    private final CompanyRepository repository;
    private final CompanyListParser parser;
    private final BoardClient boards;
    private final Clock clock;
    private final Path folder;

    public CompanyService(CompanyRepository repository, CompanyListParser parser, BoardClient boards, Clock clock, AgentProperties properties) {
        this.repository = repository;
        this.parser = parser;
        this.boards = boards;
        this.clock = clock;
        this.folder = properties.dataDir().resolve("company-lists");
    }

    public synchronized Company findOrCreate(String name, Origin origin) {
        String key = CompanyNames.normalize(name);
        if (key.isBlank()) throw new UserFacingException("Please enter a company name.");
        return repository.findByNormalizedName(key).orElseGet(() -> {
            Company c = new Company();
            c.setName(name.strip());
            c.setNormalizedName(key);
            c.setOrigin(origin);
            c.setFirstSeenAt(clock.instant());
            return repository.save(c);
        });
    }

    /** Adds the listed companies as search priorities. Lists accumulate; each company remembers which files named it. */
    public int importList(String filename, byte[] content) {
        String ext = DocumentText.extension(filename, CompanyListParser.TYPES);
        String label = Path.of(filename.replace('\\', '/')).getFileName().toString();
        Path file = folder.resolve(Texts.sha256(content) + "." + ext);
        try {
            Files.createDirectories(folder);
            if (Files.notExists(file)) Files.write(file, content);
        } catch (IOException e) {
            throw new UserFacingException("The list could not be saved.", e);
        }
        return prioritize(parser.parse(file, ext), label);
    }

    public int prioritize(List<String> names, String reference) {
        for (String name : names) {
            Company c = findOrCreate(name, Origin.UPLOADED);
            c.setPriority(true);
            String refs = c.getSourceReferences();
            if (refs == null) c.setSourceReferences(reference);
            else if (!List.of(refs.split("; ")).contains(reference)) c.setSourceReferences(refs + "; " + reference);
            repository.save(c);
        }
        return names.size();
    }

    public void clearPriority(UUID id) {
        repository.findById(id).ifPresent(c -> {
            c.setPriority(false);
            repository.save(c);
        });
    }

    @SuppressWarnings("unchecked")
    public void ensureStarters() {
        try (InputStream in = new ClassPathResource("catalog/companies.yml").getInputStream()) {
            for (Map<String, String> row : (List<Map<String, String>>) new Yaml().load(in)) {
                Company c = findOrCreate(row.get("name"), Origin.STARTER);
                if (c.hasBoard()) continue;
                c.setBoardProvider(BoardProvider.valueOf(row.get("provider")));
                c.setBoardSlug(row.get("slug"));
                c.setBoardVerified(true);
                if (c.getBusinessModel() == BusinessModel.UNKNOWN) c.setBusinessModel(BusinessModel.valueOf(row.get("model")));
                repository.save(c);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Attaches a board found through a link that a person or a search result supplied. */
    public void attachBoard(Company company, String url) {
        if (company.hasBoard()) return;
        BoardProvider.fromUrl(url).ifPresent(board -> attach(company, board, true));
    }

    /**
     * Looks for the employer's public job feed under its own name. The match only counts as verified when the platform
     * reports the same company name; otherwise it is shown as needing verification.
     */
    public boolean locateBoard(Company company) {
        if (company.hasBoard()) return true;
        boolean unreachable = false;
        for (String slug : CompanyNames.slugGuesses(company.getName())) {
            for (BoardProvider provider : BoardProvider.values()) {
                try {
                    String owner = boards.boardOwner(provider, slug);
                    if (owner != null && !CompanyNames.normalize(owner).equals(company.getNormalizedName())) continue;
                    attach(company, new Board(provider, slug), owner != null);
                    return true;
                } catch (BoardClient.BoardException e) {
                    unreachable |= !e.missing();
                }
            }
        }
        company.setLastSearchStatus(unreachable ? "Some job feeds could not be reached" : "No public job feed found; check its careers page");
        repository.save(company);
        return false;
    }

    private void attach(Company company, Board board, boolean verified) {
        company.setBoardProvider(board.provider());
        company.setBoardSlug(board.slug());
        company.setBoardVerified(verified);
        repository.save(company);
    }
}
