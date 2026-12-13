package iscot.events;

import java.io.Serializable;
import java.util.Objects;

import iscot.enums.Areas;
import iscot.enums.Type;

// classe de topo de todos os eventos. Serializable p poder ir nos canais de objetos
// o type e a area dizem ao servidor em que fila o evento entra
public abstract class Event implements Serializable {
    
    private static final long serialVersionUID = 1L;

    private final Type type;
    private final Areas area;

    // -1 significa que o server ainda nao atribuiu um id
    private long eventId = -1;

    protected Event(Type type, Areas area) {
        this.area = Objects.requireNonNull(area, "A área é obrigatória.");
        this.type = Objects.requireNonNull(type, "O tipo é obrigatório.");
    }
    public Type getType(){
        return type;
    }
    public Areas getArea() {
        return area;
    }
    public synchronized long getEventId(){
        return eventId;
    }
    // Deve ser chamado pelo server uma unica vez, antes de publicar o evento
    public synchronized void assignEventId(long eventId){
        if(eventId < 0){
            throw new IllegalArgumentException("O eventId não pode ser negativo");
        }
        if(this.eventId != -1){
            throw new IllegalStateException("Este evento já tem um eventId atríbuido.");
        }
        this.eventId = eventId;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "[type=" + type + ", area=" + area + ", eventId=" + eventId + "]";
    }
    
}
