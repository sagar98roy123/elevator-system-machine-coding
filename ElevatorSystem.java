package com.sagarroy.machine_coding.elevetor;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

enum Direction{ UP, DOWN, IDLE }
enum RequestType{ INTERNAL, EXTERNAL }

@Data
@AllArgsConstructor
class Building{
    private List<Elevator> elevators;
    private Schedular schedular;
    ElevatorController controller;
}

@Data
@AllArgsConstructor
class Request{
    int sourceFloor;
    int destinationFloor;
    Direction direction;
    RequestType type;
}

@Slf4j
@Data
class Elevator implements Runnable{
    int id;
    AtomicInteger currentFloor;
    Direction direction;
    ElevatorState state;
    int capacity;
    int currentLoad;
    PriorityQueue<Integer> requests;
    Lock lock;
    Condition condition;
    volatile boolean running;

    public Elevator(int id){
        this.id = id;
        this.currentFloor = new AtomicInteger(0);
        this.direction = Direction.IDLE;
        this.state = new IdleState();
        this.capacity = 10;
        this.requests = new PriorityQueue<>();
        this.lock = new ReentrantLock();
        this.condition = lock.newCondition();
        this.running = true;
    }

    public void addRequest(int floor){
        lock.lock();
        try{
            requests.offer(floor);
            condition.signal();
        }
        finally {
            lock.unlock();
        }
    }

    public void openDoor(){
        log.info("Elevator {} is opening the door at floor {}", id, currentFloor);
        try{
            Thread.sleep(2000);
        } catch (InterruptedException e) {
            log.error("Problem occurred while opening the elevator {} on the {} floor", id, currentFloor);
        }
        closeDoor();
    }

    public void closeDoor(){
        log.info("Elevator {} is closing the door at floor {}", id, currentFloor);
    }

    @Override
    public void run() {
        while(running){
            lock.lock();
            try{
                while(requests.isEmpty()){
                    condition.await();
                }
                Thread.sleep(1000);
                state.handle(this);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            finally {
                lock.unlock();
            }
        }
    }
}

interface ElevatorState{
    void handle(Elevator elevator);
    default void sync(Elevator elevator){
        if(!elevator.requests.isEmpty()){
            int target = elevator.requests.peek();
            if(target > elevator.currentFloor.get()){
                elevator.state = new MovingUpState();
                elevator.direction = Direction.UP;
            }
            else if(target < elevator.currentFloor.get()){
                elevator.state = new MovingDownState();
                elevator.direction = Direction.DOWN;
            }
            else{
                elevator.direction = Direction.IDLE;
            }
        }
    }
}

@Data
@Slf4j
class MaintenanceState implements ElevatorState{
    @Override
    public void handle(Elevator elevator) {
        log.error("Elevator {} is under maintenance", elevator.id);
    }
}

@Data
class IdleState implements ElevatorState{

    @Override
    public void handle(Elevator elevator) {
        sync(elevator);
    }
}

@Data
@Slf4j
class MovingUpState implements ElevatorState{
    @Override
    public void handle(Elevator elevator) {
        if(!elevator.requests.isEmpty()) {
            int target = elevator.requests.peek();
            if(target>elevator.currentFloor.get()) {
                elevator.currentFloor.incrementAndGet();
                log.info("Elevator {} is moving up to floor {}", elevator.id, elevator.currentFloor);
            }
        }
        if(elevator.requests.isEmpty()){
            elevator.state = new IdleState();
        }
        else if(elevator.requests.contains(elevator.currentFloor.get())){
            elevator.openDoor();
            elevator.requests.remove(elevator.currentFloor.get());
        }
        sync(elevator);
    }
}

@Data
@Slf4j
class MovingDownState implements ElevatorState{
    @Override
    public void handle(Elevator elevator) {
        if(!elevator.requests.isEmpty()) {
            int target = elevator.requests.peek();
            if (target < elevator.currentFloor.get()) {
                elevator.currentFloor.decrementAndGet();
                log.info("Elevator {} is moving down to floor {}", elevator.id, elevator.currentFloor);
            }
        }
        if(elevator.requests.isEmpty()){
            elevator.state = new IdleState();
        }
        else if(elevator.requests.contains(elevator.currentFloor.get())){
            elevator.openDoor();
            elevator.requests.remove(elevator.currentFloor.get());
        }
        sync(elevator);
    }
}

interface Schedular{
    Elevator assignElevator(Building building, Request request);
}

class NearestClassSchedular implements Schedular{
    @Override
    public Elevator assignElevator(Building building, Request request) {
        Elevator best = null;
        int bestDistance = Integer.MAX_VALUE;
        for(Elevator e: building.getElevators()){
            if(e.state instanceof MaintenanceState) continue;
            int dist = Math.abs(e.currentFloor.get() - request.sourceFloor);
            if(dist < bestDistance){
                bestDistance = dist;
                best = e;
            }
        }
        return best;
    }
}

class ElevatorController{
    public void handleExternalRequest(Building building, Request request){
        Elevator assigned = building.getSchedular().assignElevator(building, request);
        if(Objects.nonNull(assigned)){
            assigned.addRequest(request.sourceFloor);
            handleInternalRequest(assigned, request.destinationFloor);
        }
    }
    public void handleInternalRequest(Elevator elevator, int dest){
        elevator.addRequest(dest);
    }
}

public class ElevatorSystem {
    public static void main(String[] args) throws InterruptedException {
        Building building = new Building(Arrays.asList(new Elevator(1), new Elevator(2)),
                new NearestClassSchedular(), new ElevatorController());

        for(Elevator e: building.getElevators()){
            new Thread(e).start();
        }
        building.getController().handleExternalRequest(building, new Request(3, 7, Direction.UP, RequestType.EXTERNAL));
        Thread.sleep(3000);
        building.getController().handleExternalRequest(building, new Request(5, 1, Direction.DOWN, RequestType.EXTERNAL));

        Thread.sleep(10000000);
        for(Elevator e: building.getElevators()){
            e.running = false;
        }
    }
}
