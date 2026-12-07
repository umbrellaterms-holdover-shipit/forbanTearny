package chatterbox;

import java.io.*;
import java.util.*;

/** Authenticated local negotiation adapter. Network IO stays outside this class and vault locks.
 * A negative promise is not an applied receipt; a prepared vote is not a completed settlement. */
final class ReplicaNegotiation implements AutoCloseable{
    private final ReplicaTransferSession session;
    private final ReplicaCoordinator lane;
    private final ReplicaTransaction.Transaction anchor;
    ReplicaNegotiation(ReplicaTransferSession session,ReplicaCoordinator lane,ReplicaTransaction.Transaction anchor)throws IOException{
        if(!session.ready()||(session.purpose()!=ReplicaTransferSession.Purpose.RETIREMENT&&session.purpose()!=ReplicaTransferSession.Purpose.SETTLEMENT)||
            !lane.matchesPair(session.pair())||!session.scope().matches(anchor))
            throw new IOException("Wrong authenticated negotiation scope");
        this.session=session;this.lane=lane;this.anchor=anchor;
    }
    private void require(boolean condition,String message)throws IOException{if(!condition)throw new IOException(message);}
    private void review(ReplicaTransferSession.Purpose purpose,String digest,String approved)throws IOException{
        require(session.ready()&&session.purpose()==purpose&&digest.equals(approved)&&digest.equals(session.reviewedDigest()),
            "Negotiation purpose or approval mismatch");
    }
    interface Step<T>{T run()throws IOException;}
    private <T>T guarded(Step<T> step)throws IOException{
        try{return step.run();}catch(IOException|RuntimeException ex){close();throw new IOException("Negotiation refused; inspect durable state before explicit reconnect",ex);}
    }
    /** Local explicit promise, persisted before any outbound bytes are returned. */
    synchronized byte[] promise(ReplicaRetirement.Promise expected,String approved)throws IOException{return guarded(()->{
        review(ReplicaTransferSession.Purpose.RETIREMENT,expected.fingerprint(),approved);
        require(!session.sender(),"Only operation receiver may promise nonapplication");
        expected.verify(anchor,lane.localReplica());
        var actual=lane.promiseRetirement(anchor,expected.conflict());
        require(expected.equals(actual),"Durable retirement promise differs");
        return session.seal("retirement-promise",actual.json());
    });}
    /** Sender-side local approval of the exact authenticated negative promise. */
    synchronized void retire(byte[] raw,ReplicaRetirement.Promise expected,String approved)throws IOException{guarded(()->{
        review(ReplicaTransferSession.Purpose.RETIREMENT,expected.fingerprint(),approved);
        require(session.sender(),"Only operation sender may retire outgoing work");
        expected.verify(anchor,lane.peerReplica());
        var actual=ReplicaRetirement.Promise.parse(session.open(raw,"retirement-promise"));
        require(expected.equals(actual),"Peer promise differs from reviewed promise");
        lane.retireOutgoing(anchor,actual);return null;
    });}
    private void settlement(ReplicaCoordinator.Settlement expected,String approved)throws IOException{
        review(ReplicaTransferSession.Purpose.SETTLEMENT,expected.digest(),approved);
        // Both sides choose the same canonical first retired operation as session anchor.
        expected.first().verify(anchor,expected.first().receiver());
        require(expected.vault().equals(lane.vaultId())&&Set.of(expected.first().sender(),expected.first().receiver()).equals(
            Set.of(lane.localReplica(),lane.peerReplica())),"Wrong settlement pair");
        require(lane.hasSettlementVote(expected),"No exact durable local prepared vote");
    }
    /** Re-emit completed vote after disconnect as well as a prepared vote. */
    synchronized byte[] vote(ReplicaCoordinator.Settlement expected,String approved)throws IOException{return guarded(()->{
        settlement(expected,approved);return session.seal("settlement-vote",expected.json());
    });}
    synchronized void acceptVote(byte[] raw,ReplicaCoordinator.Settlement expected,String approved)throws IOException{
        acceptVote(raw,expected,approved,()->{});
    }
    synchronized void acceptVote(byte[] raw,ReplicaCoordinator.Settlement expected,String approved,ReplicaCoordinator.Fault fault)throws IOException{guarded(()->{
        settlement(expected,approved);
        var actual=ReplicaCoordinator.Settlement.parse(session.open(raw,"settlement-vote"));
        require(expected.equals(actual),"Peer vote differs from reviewed settlement");
        lane.approveSettlement(actual,fault);return null;
    });}
    @Override public synchronized void close(){session.close();}
}
