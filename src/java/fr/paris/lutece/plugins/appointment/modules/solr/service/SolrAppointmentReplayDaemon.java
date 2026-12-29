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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import fr.paris.lutece.portal.service.daemon.Daemon;
import fr.paris.lutece.portal.service.util.RepeatedErrorLog;
import jakarta.enterprise.inject.spi.CDI;

/**
 * Does again the updates of the appointment index that failed, once Solr answers. A form is indexed once, whatever the number of its updates, with its current
 * data, or removed if it no longer exists : the order of the updates does not matter, and two instances may do the same one.
 */
public class SolrAppointmentReplayDaemon extends Daemon
{
    /** The id of the daemon */
    static final String ID = "appointmentSolrReplay";
    private static final Logger LOGGER = LogManager.getLogger( );
    private static final RepeatedErrorLog REPEATED_ERRORS = new RepeatedErrorLog( LOGGER );
    /** the run stops there : the cause is then probably the same for all, and the next run starts with other forms */
    private static final int MAX_FAILURES = 20;

    /** the runs with failures since the last one without */
    private int _nFailedRuns;

    /** Does the update of a form */
    interface FormUpdate
    {
        /**
         * @param nIdForm
         *            the form
         * @param listActions
         *            the actions to remove once it succeeded
         * @return whether it succeeded
         */
        boolean reindex( int nIdForm, List<Integer> listActions );
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void run( )
    {
        setLastRunLogs( replay( CDI.current( ).select( SolrAppointmentListener.class ).get( )::reindexForm ) );
    }

    /**
     * Does the pending updates
     *
     * @param update
     *            the update of a form
     * @return the logs of the run
     */
    String replay( FormUpdate update )
    {
        Map<Integer, List<Integer>> mapActions = PendingSolrActions.list( );
        if ( mapActions.isEmpty( ) )
        {
            return "No pending update";
        }

        // a form always refused must not keep the others behind it
        List<Integer> listForms = new ArrayList<>( mapActions.keySet( ) );
        Collections.shuffle( listForms );
        int nDone = 0;
        int nFailed = 0;
        for ( int nIdForm : listForms )
        {
            if ( reindex( update, nIdForm, mapActions.get( nIdForm ) ) )
            {
                nDone++;
            }
            else
            {
                nFailed++;
                if ( SolrAppointmentLog.isOutage( ) || nFailed >= MAX_FAILURES )
                {
                    break;
                }
            }
        }

        int nPending = PendingSolrActions.list( ).size( );
        if ( nFailed > 0 )
        {
            // once by run of the daemon
            _nFailedRuns++;
            LOGGER.warn( "The appointment index of Solr is not up to date : {} form(s) pending, tried again at the next run of the daemon", nPending );
        }
        else
        {
            LOGGER.info( "{} pending form(s) of the appointment index of Solr updated, after {} failed run(s) on this instance", nDone, _nFailedRuns );
            _nFailedRuns = 0;
        }
        return nDone + " form(s) updated, " + nFailed + " failed, " + nPending + " pending";
    }

    /** An unexpected error on a form must not stop the others */
    private static boolean reindex( FormUpdate update, int nIdForm, List<Integer> listActions )
    {
        try
        {
            return update.reindex( nIdForm, listActions );
        }
        catch( RuntimeException e )
        {
            LOGGER.debug( "The update of the form {} failed", nIdForm, e );
            REPEATED_ERRORS.errorWithoutException( "appointment.solr.action",
                    "The form " + nIdForm + " cannot be updated in the appointment index of Solr (" + RepeatedErrorLog.describe( e ) + "), it is tried again", e );
            return false;
        }
    }
}
