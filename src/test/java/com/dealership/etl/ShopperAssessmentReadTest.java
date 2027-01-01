package com.dealership.etl;

import com.dealership.model.AftermarketBand;
import com.dealership.model.Car;
import com.dealership.model.ReliabilityBand;
import com.dealership.model.ShopperAssessment;
import com.dealership.preference.VehicleUseCase;
import com.dealership.preference.UserPreferences;
import com.dealership.repository.JdbcCarRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.List;

import static com.dealership.etl.AssessmentFixtures.approve;
import static com.dealership.etl.AssessmentFixtures.approved;
import static com.dealership.etl.AssessmentFixtures.draft;
import static com.dealership.etl.AssessmentFixtures.givePowertrainCodes;
import static com.dealership.etl.AssessmentFixtures.submit;
import static com.dealership.etl.AssessmentFixtures.transaction;
import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Stage 6 item 6 in the database: JdbcCarRepository reads what shoppers see from the published assessment (its band's
 * description and its notes, in a fixed order), and nothing for a car without one. Made-up values, `_test` only.
 */
class ShopperAssessmentReadTest {

    private static final String OWNER_NAME = "test owner";
    private static final String SPORT = "t-civic-sport-2024";
    private static final String HATCH = "t-civic-hatch-2024";

    private DataSource db;
    private AssessmentPublisher publisher;
    private JdbcCarRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        givePowertrainCodes(db);
        publisher = new AssessmentPublisher(db);
        repository = new JdbcCarRepository(db);
    }

    private void note(int id, String area, String note) throws Exception {
        transaction(db, "UPDATE research_areas SET shopper_note = '" + note + "' WHERE assessment_id = " + id
                + " AND area = '" + area + "'");
    }

    private void worthKnowing(int id, String topic, String note) throws Exception {
        transaction(db, "INSERT INTO assessment_notes (assessment_id, dimension, topic, note) VALUES (" + id
                + ", 'RELIABILITY', '" + topic + "', '" + note + "')");
    }

    private Car car(String publicId) {
        return repository.findById(publicId).orElseThrow();
    }

    @Test
    void notesComeInRubricOrderThenWorthKnowingInTheOrderWritten() throws Exception {
        int id = draft(db, "RELIABILITY", 70, SPORT);
        // Written out of order on purpose: the rubric order puts ENGINE before BRAKES, whatever the writing order.
        worthKnowing(id, "PAINT", "test: paint peels on the roof");
        note(id, "BRAKES", "test: rear calipers seize");
        worthKnowing(id, "BODY", "test: door seals wear");
        note(id, "ENGINE", "test: oil consumption is worth checking");
        submit(db, id);
        approve(db, id);
        publisher.publish(id, OWNER_NAME);

        assertEquals(new ShopperAssessment(ReliabilityBand.BAND_60.description(), List.of(
                        "test: oil consumption is worth checking", "test: rear calipers seize",
                        "test: paint peels on the roof", "test: door seals wear")),
                car(SPORT).getReliabilityForShoppers());
        assertEquals(new BigDecimal("70"), car(SPORT).getReliabilityScore(), "the score is still read, for ranking");
    }

    @Test
    void aPublishedAssessmentWithoutNotesHasAnEmptyList() throws Exception {
        publisher.publish(approved(db, "AFTERMARKET", 80, SPORT, HATCH), OWNER_NAME);

        ShopperAssessment expected = new ShopperAssessment(AftermarketBand.BAND_75.description(), List.of());
        assertEquals(expected, car(SPORT).getAftermarketForShoppers());
        assertEquals(expected, car(HATCH).getAftermarketForShoppers());
        assertNull(car(SPORT).getReliabilityForShoppers(), "reliability is not published");
    }

    @Test
    void withoutAPublishedAssessmentThereAreNoShopperWords() throws Exception {
        int notPublished = approved(db, "RELIABILITY", 70, SPORT);   // approved, waiting to be published

        assertNull(car(SPORT).getReliabilityForShoppers());
        assertNull(car(HATCH).getReliabilityForShoppers());
        assertNull(car(HATCH).getAftermarketForShoppers());
        assertEquals(List.of(notPublished), publisher.waitingToPublish().stream()
                .map(AssessmentPublisher.Waiting::assessmentId).toList());
    }

    @Test
    void aReplacementShowsItsOwnWords() throws Exception {
        int original = draft(db, "RELIABILITY", 70, SPORT);
        note(original, "ENGINE", "test: the original note");
        submit(db, original);
        approve(db, original);
        publisher.publish(original, OWNER_NAME);
        int replacement = draft(db, "RELIABILITY", 45, SPORT);
        note(replacement, "COOLING_SYSTEM", "test: the replacement note");
        submit(db, replacement);
        approve(db, replacement);
        publisher.publish(replacement, OWNER_NAME);

        assertEquals(new ShopperAssessment(ReliabilityBand.BAND_40.description(),
                List.of("test: the replacement note")), car(SPORT).getReliabilityForShoppers());
    }

    @Test
    void everyWayOfReadingCarsReadsTheSameWords() throws Exception {
        int id = draft(db, "RELIABILITY", 70, SPORT, HATCH);
        note(id, "ENGINE", "test: oil consumption is worth checking");
        submit(db, id);
        approve(db, id);
        publisher.publish(id, OWNER_NAME);
        ShopperAssessment expected = car(SPORT).getReliabilityForShoppers();
        UserPreferences prefs = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(1_000_000)).primaryUseCase(VehicleUseCase.DAILY_DRIVING).build();

        for (List<Car> cars : List.of(repository.findAll(), repository.findMatching(prefs, 2027))) {
            assertEquals(2, cars.size());
            cars.forEach(c -> assertEquals(expected, c.getReliabilityForShoppers(), c.getId()));
        }
    }
}
