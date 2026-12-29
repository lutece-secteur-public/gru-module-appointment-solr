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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ConnectException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import fr.paris.lutece.plugins.appointment.modules.solr.service.SolrAppointmentLog.Operation;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.common.SolrException;
import org.apache.solr.common.SolrException.ErrorCode;

/**
 * The failed writes of the appointments in the index are written once with their cause and the way to repair the index
 */
public class SolrAppointmentLogTest
{
    private static final String CANARY = "canary-url-or-body";

    private final List<LogEvent> _listEvents = new CopyOnWriteArrayList<>( );
    private org.apache.logging.log4j.core.Logger _logger;
    private AbstractAppender _appender;
    private Level _previousLevel;
    private Runnable _previousWakeUp;
    private final AtomicInteger _nWakeUps = new AtomicInteger( );

    @BeforeEach
    void startCapture( )
    {
        _previousWakeUp = SolrAppointmentLog._wakeUp;
        SolrAppointmentLog._wakeUp = _nWakeUps::incrementAndGet;
        for ( Operation operation : Operation.values( ) )
        {
            SolrAppointmentLog.answered( operation );
        }

        _nWakeUps.set( 0 );
        _logger = (org.apache.logging.log4j.core.Logger) LogManager.getLogger( SolrAppointmentLog.class );
        _appender = new AbstractAppender( "SolrAppointmentLogTest", null, null, true, Property.EMPTY_ARRAY )
        {
            @Override
            public void append( LogEvent event )
            {
                _listEvents.add( event.toImmutable( ) );
            }
        };
        _previousLevel = _logger.getLevel( );
        _appender.start( );
        _logger.addAppender( _appender );
        _logger.setLevel( Level.INFO );
    }

    @AfterEach
    void stopCapture( )
    {
        _logger.removeAppender( _appender );
        _logger.setLevel( _previousLevel );
        _appender.stop( );

        for ( Operation operation : Operation.values( ) )
        {
            SolrAppointmentLog.answered( operation );
        }
        SolrAppointmentLog._wakeUp = _previousWakeUp;
    }

    /**
     * An outage is written once, then its end, which wakes up the daemon of the pending updates
     */
    @Test
    void testOutageThenReturn( )
    {
        SolrAppointmentLog.failed( Operation.FORM_WRITE, "slot 1", new SolrServerException( CANARY, new ConnectException( CANARY ) ) );
        SolrAppointmentLog.failed( Operation.FORM_WRITE, "slot 2", new SolrServerException( CANARY, new ConnectException( CANARY ) ) );
        assertEquals( 1, _listEvents.size( ) );
        assertLine( 0, Level.ERROR, "Solr cannot be reached" );
        assertLine( 0, Level.ERROR, "it stays in the queue" );
        assertTrue( SolrAppointmentLog.isPaused( ) );
        assertEquals( 0, _nWakeUps.get( ) );

        SolrAppointmentLog.answered( Operation.FORM_WRITE );
        SolrAppointmentLog.answered( Operation.FORM_WRITE );
        assertEquals( 2, _listEvents.size( ) );
        assertLine( 1, Level.INFO, "answers again after 2 failed write(s)" );
        assertFalse( SolrAppointmentLog.isPaused( ) );
        assertEquals( 1, _nWakeUps.get( ), "not at each success" );
    }

    /**
     * Each removal that failed is named, even during an outage: its document stays searchable
     */
    @Test
    void testEachFailedRemovalIsNamed( )
    {
        SolrAppointmentLog.removalFailed( Operation.FORM_REMOVAL, "appointment 1", new SolrServerException( CANARY, new ConnectException( CANARY ) ) );
        SolrAppointmentLog.removalFailed( Operation.FORM_REMOVAL, "appointment 2", new SolrServerException( CANARY, new ConnectException( CANARY ) ) );
        assertEquals( 3, _listEvents.size( ) );
        assertLine( 0, Level.ERROR, "cannot be reached" );
        assertLine( 1, Level.WARN, "appointment 1" );
        assertLine( 2, Level.WARN, "appointment 2" );
    }

    /**
     * A refusal names its status, two statuses are two conditions, a gateway status is an outage
     */
    @Test
    void testStatuses( )
    {
        for ( int i = 0; i < 3; i++ )
        {
            SolrAppointmentLog.failed( Operation.FORM_WRITE, "slot 1", new SolrException( ErrorCode.UNAUTHORIZED, CANARY ) );
            SolrAppointmentLog.failed( Operation.FORM_WRITE, "slot 1", new SolrException( ErrorCode.NOT_FOUND, CANARY ) );
        }

        SolrAppointmentLog.failed( Operation.FORM_WRITE, "slot 1", new SolrException( ErrorCode.SERVICE_UNAVAILABLE, CANARY ) );
        assertEquals( 3, _listEvents.size( ) );
        assertLine( 0, Level.ERROR, "refused a write (status 401)" );
        assertLine( 1, Level.ERROR, "refused a write (status 404)" );
        assertLine( 2, Level.ERROR, "cannot be reached (status 503)" );
    }

    /**
     * Any other error is written each time, with its identifier
     */
    @Test
    void testOtherErrorIsWrittenEachTime( )
    {
        SolrAppointmentLog.failed( Operation.FORM_WRITE, "slot 1", new SolrServerException( CANARY, null ) );
        SolrAppointmentLog.failed( Operation.FORM_WRITE, "slot 2", new SolrServerException( CANARY, null ) );
        assertEquals( 2, _listEvents.size( ) );
        assertLine( 1, Level.ERROR, "slot 2" );
    }


    /**
     * The success of an operation does not end the refusals of another one
     */
    @Test
    void testRefusalLastsUntilItsOperationSucceeds( )
    {
        SolrAppointmentLog.failed( Operation.FORM_WRITE, "document 1", new SolrException( ErrorCode.UNAUTHORIZED, CANARY ) );
        SolrAppointmentLog.answered( Operation.FORM_REMOVAL );
        SolrAppointmentLog.failed( Operation.FORM_WRITE, "document 2", new SolrException( ErrorCode.UNAUTHORIZED, CANARY ) );
        assertEquals( 1, _listEvents.size( ) );

        SolrAppointmentLog.answered( Operation.FORM_WRITE );
        assertEquals( 2, _listEvents.size( ) );
        assertLine( 1, Level.INFO, "after 2 failed write(s)" );
    }

    private void assertLine( int nIndex, Level level, String strFragment )
    {
        LogEvent event = _listEvents.get( nIndex );
        String strMessage = event.getMessage( ).getFormattedMessage( );
        assertEquals( level, event.getLevel( ), strMessage );
        assertTrue( strMessage.contains( strFragment ), strMessage );
        assertFalse( strMessage.contains( CANARY ), strMessage );
        assertNull( event.getThrown( ), "no exception, its message may hold the URL" );
    }
}
