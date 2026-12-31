package io.github.ffetih.ftgo.courier;

import io.github.ffetih.ftgo.TestDatabase;
import io.github.ffetih.ftgo.order.OrderAccepted;
import io.github.ffetih.ftgo.order.OrderCancelled;
import io.github.ffetih.ftgo.order.OrderReady;
import io.github.ffetih.ftgo.order.OrderState;
import io.github.ffetih.ftgo.order.Orders;
import io.github.ffetih.ftgo.shared.Address;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static io.github.ffetih.ftgo.TestUsers.consumer;
import static io.github.ffetih.ftgo.TestUsers.courier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/** Starts only this module. The orders are not there, the test says in which state they are. */
@ApplicationModuleTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class CourierModuleTests {

  private static final Instant EARLY = Instant.parse("2027-01-01T18:00:00Z");

  private static final Instant LATE = Instant.parse("2027-01-01T19:00:00Z");

  @MockitoBean
  private Orders orders;

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private CourierRepository couriers;

  @Autowired
  private DeliveryRepository deliveries;

  @Autowired
  private Dispatcher dispatcher;

  @Autowired
  private FailedEventPublications failedEvents;

  @BeforeEach
  void startWithNothing() {
    deliveries.deleteAll();
    couriers.deleteAll();
    when(orders.stateOf(anyLong())).thenReturn(OrderState.ACCEPTED);
  }

  @Test
  void givesAnAcceptedOrderToAFreeCourier(Scenario scenario) {
    var courierId = courierOnDuty();

    scenario.publish(accepted(1, EARLY))
        .andWaitForStateChange(() -> deliveries.findById(1L))
        .andVerify(delivery -> {
          assertThat(delivery.orElseThrow().getState()).isEqualTo(DeliveryState.ASSIGNED);
          assertThat(delivery.orElseThrow().getCourierId()).isEqualTo(courierId);
        });
    assertThat(stateOfCourier(courierId)).isEqualTo(CourierState.BUSY);
  }

  @Test
  void letsADeliveryWaitWhenNobodyIsFree() {
    dispatcher.add(accepted(1, LATE));
    dispatcher.add(accepted(2, EARLY));
    assertThat(stateOfDelivery(1)).isEqualTo(DeliveryState.WAITING);
    assertThat(stateOfDelivery(2)).isEqualTo(DeliveryState.WAITING);

    var courierId = courierOnDuty();

    // the one that is ready first goes first, the other one waits until the courier is back
    assertThat(stateOfDelivery(2)).isEqualTo(DeliveryState.ASSIGNED);
    assertThat(stateOfDelivery(1)).isEqualTo(DeliveryState.WAITING);
    when(orders.stateOf(anyLong())).thenReturn(OrderState.READY);
    dispatcher.pickUp(2);
    dispatcher.deliver(2);
    assertThat(stateOfDelivery(1)).isEqualTo(DeliveryState.ASSIGNED);
    assertThat(stateOfCourier(courierId)).isEqualTo(CourierState.BUSY);
  }

  @Test
  void freesTheCourierWhenTheOrderIsCancelled(Scenario scenario) {
    var courierId = courierOnDuty();
    dispatcher.add(accepted(1, EARLY));

    scenario.publish(new OrderCancelled(1, EARLY))
        .andWaitForStateChange(() -> stateOfDelivery(1), state -> state == DeliveryState.CANCELLED)
        .andVerify(state -> assertThat(stateOfCourier(courierId)).isEqualTo(CourierState.FREE));
  }

  @Test
  void acceptsTheEventsInAnyOrderAndTwice() {
    dispatcher.add(accepted(1, EARLY));
    dispatcher.add(accepted(1, EARLY));
    assertThat(deliveries.count()).isEqualTo(1);

    // order 2: the news that it is cancelled comes first
    when(orders.stateOf(2)).thenReturn(OrderState.CANCELLED);
    dispatcher.cancel(2);
    dispatcher.add(accepted(2, EARLY));
    assertThat(deliveries.existsById(2L)).isFalse();
  }

  @Test
  void tellsTheCourierThatTheFoodIsReady(Scenario scenario) {
    courierOnDuty();
    dispatcher.add(accepted(1, EARLY));
    assertThat(mvc.get().uri("/deliveries/1").with(courier("can")))
        .bodyJson().extractingPath("$.foodReady").isEqualTo(false);

    scenario.publish(new OrderReady(1, EARLY))
        .andWaitForStateChange(() -> deliveries.findById(1L).orElseThrow().isFoodReady(), ready -> ready)
        .andVerify(ready -> assertThat(mvc.get().uri("/deliveries/1").with(courier("can")))
            .bodyJson().extractingPath("$.foodReady").isEqualTo(true));

    // the kitchen was faster than the first event
    when(orders.stateOf(2)).thenReturn(OrderState.READY);
    dispatcher.foodIsReady(2);
    dispatcher.add(accepted(2, EARLY));
    assertThat(deliveries.findById(2L).orElseThrow().isFoodReady()).isTrue();
  }

  @Test
  void getsAnEventAgainAfterAFailure(Scenario scenario) {
    when(orders.stateOf(1)).thenThrow(new IllegalStateException("on purpose")).thenReturn(OrderState.ACCEPTED);

    scenario.publish(accepted(1, EARLY)).andWaitForStateChange(() -> {
      failedEvents.resubmit(ResubmissionOptions.defaults());
      return deliveries.findById(1L);
    }).andVerify(delivery -> assertThat(delivery).isPresent());
  }

  @Test
  void leavesNobodyWaitingWhenAllComeAtOnce() throws Exception {
    var tasks = new ArrayList<Runnable>();
    for (int i = 1; i <= 10; i++) {
      var orderId = i;
      var courierId = couriers.save(new Courier("courier-" + i, "Courier", String.valueOf(i))).getId();
      tasks.add(() -> dispatcher.add(accepted(orderId, EARLY)));
      tasks.add(() -> dispatcher.startWork(courierId));
    }

    try (var executor = Executors.newFixedThreadPool(8)) {
      var results = new ArrayList<Future<?>>();
      tasks.forEach(task -> results.add(executor.submit(task)));
      for (var result : results) {
        result.get();
      }
    }

    assertThat(deliveries.findAll()).hasSize(10).extracting(Delivery::getState).containsOnly(DeliveryState.ASSIGNED);
    assertThat(deliveries.findAll()).extracting(Delivery::getCourierId).doesNotHaveDuplicates();
  }

  @Test
  void doesNotLetACourierGoWithADelivery() {
    var courierId = courierOnDuty();
    dispatcher.add(accepted(1, EARLY));

    assertThatThrownBy(() -> dispatcher.stopWork(courierId)).isInstanceOf(NotPossibleException.class);
    dispatcher.cancel(1);
    dispatcher.stopWork(courierId);
    assertThat(stateOfCourier(courierId)).isEqualTo(CourierState.OFF_DUTY);
  }

  @Test
  void showsACourierOnlyHisOwnWork() {
    var courierId = courierOnDuty();
    dispatcher.add(accepted(1, EARLY));
    dispatcher.add(accepted(2, LATE));

    assertThat(mvc.get().uri("/deliveries/1").with(courier("can"))).hasStatusOk();
    assertThat(mvc.get().uri("/deliveries/1").with(courier("another"))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.post().uri("/deliveries/1/delivered").with(courier("another"))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri("/deliveries/2").with(courier("can"))).as("waits").hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.post().uri("/couriers/" + courierId + "/off-duty").with(courier("another")))
        .hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri("/couriers/" + courierId).with(consumer("can"))).hasStatus(HttpStatus.FORBIDDEN);
  }

  @Test
  void listsMyDeliveries() {
    assertThat(mvc.get().uri("/couriers/me").with(courier("can"))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri("/deliveries").with(courier("can"))).hasStatusOk().bodyJson().isEqualTo("[]");

    courierOnDuty();
    dispatcher.add(accepted(1, EARLY));
    dispatcher.add(accepted(2, LATE));

    assertThat(mvc.get().uri("/couriers/me").with(courier("can")))
        .bodyJson().extractingPath("$.state").isEqualTo("BUSY");
    // the second one still waits, so it belongs to nobody
    assertThat(mvc.get().uri("/deliveries").with(courier("can"))).bodyJson().isLenientlyEqualTo("""
        [{"orderId": 1, "state": "ASSIGNED", "restaurantName": "Ocakbasi"}]""");
    assertThat(mvc.get().uri("/deliveries").with(courier("another"))).bodyJson().isEqualTo("[]");
  }

  private long courierOnDuty() {
    var id = couriers.save(new Courier("can", "Can", "Demir")).getId();
    dispatcher.startWork(id);
    return id;
  }

  private CourierState stateOfCourier(long id) {
    return couriers.findById(id).orElseThrow().getState();
  }

  private DeliveryState stateOfDelivery(long orderId) {
    return deliveries.findById(orderId).orElseThrow().getState();
  }

  private static OrderAccepted accepted(long orderId, Instant readyBy) {
    return new OrderAccepted(orderId, "Ocakbasi", new Address("Istiklal 1", null, "Istanbul", null, "34430"),
        new Address("Bagdat 5", null, "Istanbul", null, "34710"), readyBy, EARLY);
  }

}
