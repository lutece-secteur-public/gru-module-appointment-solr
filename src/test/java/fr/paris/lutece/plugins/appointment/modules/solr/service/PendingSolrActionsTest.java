/*
 * Copyright (c) 2002-2021, City of Paris
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 *  1. Redistributions of source code must retain the above copyright notice
 *     and the following disclaimer.
 *
 *  2. Redistributions in binary form must reproduce the above copyright notice
 *     and the following disclaimer in the documentation and/or other materials
 *     provided with the distribution.
 *
 *  3. Neither the name of 'Mairie de Paris' nor 'Lutece' nor the names of its
 *     contributors may be used to endorse or promote products derived from
 *     this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 *
 * License 1.0
 */
package fr.paris.lutece.plugins.appointment.modules.solr.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.solr.client.solrj.SolrServerException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.appointment.modules.solr.service.SolrAppointmentLog.Operation;

/**
 * An update of the index that fails stays in the queue, and is done again
 */
public class PendingSolrActionsTest
{
    private final MemoryQueue _queue = new MemoryQueue( );
    private final SolrAppointmentReplayDaemon _daemon = new SolrAppointmentReplayDaemon( );
    private final List<Integer> _listIndexed = new ArrayList<>( );
    private final Set<Integer> _setRefused = new HashSet<>( );
    private boolean _bDown;
    private PendingSolrActions.Queue _previousQueue;
    private Runnable _previousWakeUp;

    /** The table */
    private static class MemoryQueue implements PendingSolrActions.Queue
    {
        private final Map<Integer, Integer> _map = new LinkedHashMap<>( );
        private int _nLastId;
        private boolean _bBroken;

        @Override
        public int add( int nIdForm )
        {
            if ( _bBroken )
            {
                throw new IllegalStateException( "no table" );
            }
            _map.put( ++_nLastId, nIdForm );
            return _nLastId;
        }

        @Override
        public void remove( int nIdAction )
        {
            _map.remove( nIdAction );
        }

        @Override
        public Map<Integer, List<Integer>> list( )
        {
            Map<Integer, List<Integer>> map = new LinkedHashMap<>( );
            _map.forEach( ( nIdAction, nIdForm ) -> map.computeIfAbsent( nIdForm, key -> new ArrayList<>( ) ).add( nIdAction ) );
            return map;
        }
    }

    @BeforeEach
    void replaceServices( )
    {
        _previousQueue = PendingSolrActions._queue;
        _previousWakeUp = SolrAppointmentLog._wakeUp;
        PendingSolrActions._queue = _queue;
        SolrAppointmentLog._wakeUp = ( ) -> { };
        SolrAppointmentLog.answered( Operation.FORM_WRITE );
    }

    @AfterEach
    void restoreServices( )
    {
        SolrAppointmentLog.answered( Operation.FORM_WRITE );
        PendingSolrActions._queue = _previousQueue;
        SolrAppointmentLog._wakeUp = _previousWakeUp;
    }

    private boolean reindex( int nIdForm, List<Integer> listActions )
    {
        _listIndexed.add( nIdForm );
        if ( _bDown )
        {
            SolrAppointmentLog.failed( Operation.FORM_WRITE, "form " + nIdForm, new SolrServerException( "down", new ConnectException( "down" ) ) );
            return false;
        }
        if ( _setRefused.contains( nIdForm ) )
        {
            return false;
        }
        PendingSolrActions.done( listActions );
        SolrAppointmentLog.answered( Operation.FORM_WRITE );
        return true;
    }

    @Test
    void aFormIsIndexedOnceWhateverTheNumberOfItsUpdates( )
    {
        PendingSolrActions.record( 1 );
        PendingSolrActions.record( 1 );
        PendingSolrActions.record( 2 );
        assertEquals( "2 form(s) updated, 0 failed, 0 pending", _daemon.replay( this::reindex ) );
        assertEquals( 2, _listIndexed.size( ) );
        assertEquals( "No pending update", _daemon.replay( this::reindex ) );
    }

    @Test
    void theRunStopsAtTheFirstFormDuringAnOutage( )
    {
        _bDown = true;
        PendingSolrActions.record( 1 );
        PendingSolrActions.record( 2 );
        assertEquals( "0 form(s) updated, 1 failed, 2 pending", _daemon.replay( this::reindex ) );
        assertEquals( 1, _listIndexed.size( ) );

        _bDown = false;
        assertEquals( "2 form(s) updated, 0 failed, 0 pending", _daemon.replay( this::reindex ) );
    }

    @Test
    void aFormAlwaysRefusedDoesNotKeepTheOthers( )
    {
        _setRefused.add( 1 );
        PendingSolrActions.record( 1 );
        PendingSolrActions.record( 2 );
        assertEquals( "1 form(s) updated, 1 failed, 1 pending", _daemon.replay( this::reindex ) );
        assertEquals( Set.of( 1 ), _queue.list( ).keySet( ) );
    }

    @Test
    void anUnexpectedErrorDoesNotStopTheOtherForms( )
    {
        PendingSolrActions.record( 1 );
        PendingSolrActions.record( 2 );
        assertEquals( "1 form(s) updated, 1 failed, 1 pending", _daemon.replay( ( nIdForm, listActions ) -> {
            if ( nIdForm == 1 )
            {
                throw new IllegalStateException( "database" );
            }
            return reindex( nIdForm, listActions );
        } ) );
    }

    @Test
    void pluginSolrLeavesThePendingUpdatesToTheModule( )
    {
        assertEquals( List.of( PendingSolrActions.TYPE ), new SolrAppointmentIndexer( ).getTypesProcessedByModule( ) );
    }

    @Test
    void anUpdateReceivedDuringTheIndexingStays( )
    {
        PendingSolrActions.record( 1 );
        String strLogs = _daemon.replay( ( nIdForm, listActions ) -> {
            PendingSolrActions.record( nIdForm );
            return reindex( nIdForm, listActions );
        } );
        assertEquals( "1 form(s) updated, 0 failed, 1 pending", strLogs );
    }

    @Test
    void theIndexingGoesOnWithoutTheQueue( )
    {
        _queue._bBroken = true;
        assertTrue( PendingSolrActions.record( 1 ).isEmpty( ) );
    }
}
