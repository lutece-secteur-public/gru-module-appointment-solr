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
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerAction;
import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerActionHome;
import fr.paris.lutece.portal.business.indexeraction.IndexerAction;
import fr.paris.lutece.portal.service.plugin.Plugin;
import fr.paris.lutece.portal.service.plugin.PluginService;
import fr.paris.lutece.portal.service.search.IndexationService;
import fr.paris.lutece.portal.service.util.RepeatedErrorLog;

/**
 * The forms whose update in Solr is not done yet, kept in the queue of plugin-solr (table solr_indexer_action) under a type of their own. An update is
 * recorded before the call to Solr and removed once it succeeded, {@link SolrAppointmentReplayDaemon} does again the ones that stay. A total indexing of
 * plugin-solr indexes all the forms, and empties the queue.
 */
final class PendingSolrActions
{
    static final String TYPE = "appointment-solr_pending_form";
    private static final String PLUGIN_SOLR = "solr";
    private static final String KEY_QUEUE = "appointment.solr.queue";
    private static final Logger LOGGER = LogManager.getLogger( );
    private static final RepeatedErrorLog REPEATED_ERRORS = new RepeatedErrorLog( LOGGER );

    /** The queue (replaced by a test double in the unit tests) */
    static Queue _queue = new DatabaseQueue( );

    /** The queue of the actions */
    interface Queue
    {
        /**
         * @param nIdForm
         *            the id of a form
         * @return the id of the new action
         */
        int add( int nIdForm );

        /**
         * @param nIdAction
         *            the id of the action to remove
         */
        void remove( int nIdAction );

        /** @return the ids of the actions of each form */
        Map<Integer, List<Integer>> list( );
    }

    /** The table of plugin-solr */
    private static final class DatabaseQueue implements Queue
    {
        @Override
        public int add( int nIdForm )
        {
            SolrIndexerAction action = new SolrIndexerAction( );
            action.setIdDocument( Integer.toString( nIdForm ) );
            action.setTypeResource( TYPE );
            action.setIdTask( IndexerAction.TASK_MODIFY );
            action.setIdPortlet( IndexationService.ALL_DOCUMENT );
            return SolrIndexerActionHome.create( action, plugin( ) );
        }

        @Override
        public void remove( int nIdAction )
        {
            SolrIndexerActionHome.remove( nIdAction, plugin( ) );
        }

        @Override
        public Map<Integer, List<Integer>> list( )
        {
            Map<Integer, List<Integer>> mapActions = new LinkedHashMap<>( );
            for ( SolrIndexerAction action : SolrIndexerActionHome.getList( plugin( ) ) )
            {
                if ( TYPE.equals( action.getTypeResource( ) ) )
                {
                    mapActions.computeIfAbsent( Integer.valueOf( action.getIdDocument( ) ), key -> new ArrayList<>( ) ).add( action.getIdAction( ) );
                }
            }
            return mapActions;
        }

        /** @return plugin-solr, whose pool holds the table */
        private static Plugin plugin( )
        {
            return PluginService.getPlugin( PLUGIN_SOLR );
        }
    }

    /** Private constructor */
    private PendingSolrActions( )
    {
    }

    /**
     * Records an update before it is done. The indexing goes on when the queue cannot be written : it is then as if the queue did not exist.
     *
     * @param nIdForm
     *            the id of the form
     * @return the ids of the actions to remove once the update succeeded
     */
    static List<Integer> record( int nIdForm )
    {
        try
        {
            int nIdAction = _queue.add( nIdForm );
            REPEATED_ERRORS.end( KEY_QUEUE );
            return List.of( nIdAction );
        }
        catch( RuntimeException e )
        {
            queueFailed( e );
            return List.of( );
        }
    }

    /**
     * Removes the actions of an update that succeeded
     *
     * @param listActions
     *            the ids of the actions
     */
    static void done( Collection<Integer> listActions )
    {
        try
        {
            listActions.forEach( _queue::remove );
        }
        catch( RuntimeException e )
        {
            queueFailed( e );
        }
    }

    /** @return the ids of the actions of each form */
    static Map<Integer, List<Integer>> list( )
    {
        return _queue.list( );
    }

    /**
     * Logs that the queue cannot be used : the indexing goes on without it
     *
     * @param e
     *            the error
     */
    private static void queueFailed( RuntimeException e )
    {
        LOGGER.debug( "The queue of the updates of the index cannot be used", e );
        REPEATED_ERRORS.errorWithoutException( KEY_QUEUE, "The queue of the updates of the appointment index of Solr cannot be used ("
                + RepeatedErrorLog.describe( e ) + ") : an update that fails now will not be done again", e );
    }
}
