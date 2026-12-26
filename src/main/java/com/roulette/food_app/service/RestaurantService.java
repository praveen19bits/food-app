package com.roulette.food_app.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.roulette.food_app.entity.RestaurantEntity;
import com.roulette.food_app.exception.NotAllowedException;
import com.roulette.food_app.exception.ResourceNotFoundException;
import com.roulette.food_app.exception.TemporarilyUnavailableException;
import com.roulette.food_app.repository.GroupRepository;
import com.roulette.food_app.repository.RestaurantRepository;

/**
 * Manages a group's list of restaurants (UC-009) and shows their details (UC-010).
 *
 * <p>Details are only a help for choosing. Reading them is limited in time and in number, so
 * that slow details can't take the database connections that voting needs (UC-011, NFR-10).
 */
@Service
public class RestaurantService {

    /** Well below the connection pool's size of 10. The rest stays free for rounds and votes. */
    private static final int MAX_CONCURRENT_DETAIL_READS = 4;

    private final GroupAccess access;
    private final GroupRepository groupRepository;
    private final RestaurantRepository restaurantRepository;
    private final JdbcClient jdbc;
    private final TransactionTemplate readOnly;
    private final Clock clock;
    private final Semaphore detailReads = new Semaphore(MAX_CONCURRENT_DETAIL_READS);

    public RestaurantService(
            GroupAccess access,
            GroupRepository groupRepository,
            RestaurantRepository restaurantRepository,
            JdbcClient jdbc,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.access = access;
        this.groupRepository = groupRepository;
        this.restaurantRepository = restaurantRepository;
        this.jdbc = jdbc;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.clock = clock;
    }

    /**
     * Adds a restaurant to the end of the group's list.
     *
     * @throws ResourceNotFoundException if the group does not exist or the user is not a member
     * @throws NotAllowedException if the user is not the owner (BR-12)
     */
    @Transactional
    public RestaurantDetails add(long groupId, String userEmail, RestaurantCmd cmd) {
        GroupMember owner = access.requireOwner(groupId, userEmail);
        var restaurant = new RestaurantEntity(groupRepository.getReferenceById(groupId), cmd.name());
        restaurant.update(cmd.name(), cmd.cuisine(), cmd.rating(), cmd.openingHours(), cmd.menu());
        return RestaurantDetails.from(restaurantRepository.save(restaurant), today(owner));
    }

    /**
     * Replaces a restaurant's data. An open round keeps the name it started with.
     *
     * @throws ResourceNotFoundException if the user is not a member, or the restaurant is not
     *         on this group's list
     * @throws NotAllowedException if the user is not the owner (BR-12)
     */
    @Transactional
    public RestaurantDetails update(long groupId, long restaurantId, String userEmail, RestaurantCmd cmd) {
        GroupMember owner = access.requireOwner(groupId, userEmail);
        RestaurantEntity restaurant = findOnList(groupId, restaurantId);
        restaurant.update(cmd.name(), cmd.cuisine(), cmd.rating(), cmd.openingHours(), cmd.menu());
        return RestaurantDetails.from(restaurant, today(owner));
    }

    /**
     * Takes a restaurant off the list for future rounds. An open round still offers it.
     *
     * @throws ResourceNotFoundException if the user is not a member, or the restaurant is not
     *         on this group's list
     * @throws NotAllowedException if the user is not the owner (BR-12)
     */
    @Transactional
    public void remove(long groupId, long restaurantId, String userEmail) {
        access.requireOwner(groupId, userEmail);
        findOnList(groupId, restaurantId).remove(clock.instant());
    }

    /**
     * Returns the details of the restaurants now on the group's list.
     *
     * @throws ResourceNotFoundException if the group does not exist or the user is not a member
     * @throws TemporarilyUnavailableException if the details can't be read quickly
     */
    public List<RestaurantDetails> detailsOfGroup(long groupId, String userEmail) {
        GroupMember member = access.requireMember(groupId, userEmail);
        return readDetails(member, () -> restaurantRepository.findByGroupIdAndRemovedAtIsNullOrderById(groupId));
    }

    /**
     * Returns the details of the restaurants offered in a round, including any that have been
     * taken off the group's list since.
     *
     * @throws ResourceNotFoundException if the round does not exist or the user is not in its group
     * @throws TemporarilyUnavailableException if the details can't be read quickly
     */
    public List<RestaurantDetails> detailsOfRound(long roundId, String userEmail) {
        GroupMember member = access.requireRoundMember(roundId, userEmail);
        return readDetails(member, () -> restaurantRepository.findOfferedInRound(roundId));
    }

    private List<RestaurantDetails> readDetails(GroupMember member, Supplier<List<RestaurantEntity>> query) {
        if (!detailReads.tryAcquire()) {
            throw unavailable(null);
        }
        try {
            return readOnly.execute(transaction -> {
                // Ends each query below after a second, and is undone with the transaction.
                jdbc.sql("SET LOCAL statement_timeout = '1s'").update();
                return query.get().stream()
                        .map(restaurant -> RestaurantDetails.from(restaurant, today(member)))
                        .toList();
            });
        } catch (DataAccessException | TransactionException | org.hibernate.HibernateException e) {
            // Loading hours and menus happens outside the repository, so Hibernate's own
            // exceptions are not translated.
            throw unavailable(e);
        } finally {
            detailReads.release();
        }
    }

    private static TemporarilyUnavailableException unavailable(Exception cause) {
        return new TemporarilyUnavailableException("Details not available right now", cause);
    }

    private RestaurantEntity findOnList(long groupId, long restaurantId) {
        return restaurantRepository
                .findByIdAndGroupIdAndRemovedAtIsNull(restaurantId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant not found"));
    }

    private int today(GroupMember member) {
        return LocalDate.now(clock.withZone(member.timeZone())).getDayOfWeek().getValue();
    }
}
